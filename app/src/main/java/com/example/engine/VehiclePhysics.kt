package com.example.engine

import com.example.data.model.CarSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class VehiclePhysics {
    var posX: Float = 0f
        private set
    var posZ: Float = 0f
        private set
    var headingRad: Float = 0f // 0 = facing -Z (north)
        private set
    var steerVisualAngle: Float = 0f
        private set

    private var velX: Float = 0f
    private var velZ: Float = 0f
    private var nitroCharge: Float = 1f
    private var checkpointIndex: Int = 0

    private var runScore: Long = 0L
    private var driftMetersFloat: Float = 0f
    private var runCheckpoints: Long = 0L
    private var earnedCredits: Long = 0L
    private var lastCheckpointPoints: Int = 0
    private var checkpointSeq: Int = 0
    private var lastDrifting: Boolean = false
    private var lastNitroActive: Boolean = false

    fun resetPosition() {
        posX = 0f
        posZ = 0f
        headingRad = 0f
        velX = 0f
        velZ = 0f
        nitroCharge = 1f
    }

    fun step(dtRaw: Float, input: ControlInput, car: CarSpec): PhysicsSnapshot {
        val dt = dtRaw.coerceIn(0.004f, 0.045f)
        val fwdX = -sin(headingRad)
        val fwdZ = -cos(headingRad)
        val rightX = cos(headingRad)
        val rightZ = -sin(headingRad)

        val forwardSpeed = velX * fwdX + velZ * fwdZ
        val lateralSpeed = velX * rightX + velZ * rightZ
        val totalSpeed = hypot(velX, velZ)
        val speedKmh = totalSpeed * 3.6f

        val nitroActive = input.nitro && nitroCharge > 0.04f && input.throttle > 0.1f
        if (nitroActive) {
            nitroCharge = max(0f, nitroCharge - dt * 0.34f)
        } else {
            val recharge = if (abs(lateralSpeed) > 4f) 0.18f else 0.08f
            nitroCharge = min(1f, nitroCharge + dt * recharge)
        }
        lastNitroActive = nitroActive

        val maxSpeedMps = (car.maxSpeedKmh / 3.6f) * if (nitroActive) car.nitroBoost else 1f
        val engineAccel = car.accelForce * input.throttle * if (nitroActive) car.nitroBoost else 1f

        var newFwd = forwardSpeed + engineAccel * dt
        if (input.brake > 0.05f) {
            val brakeDecel = 38f * input.brake
            newFwd = if (newFwd > 0.8f) {
                max(0f, newFwd - brakeDecel * dt)
            } else {
                max(-16f, newFwd - 14f * input.brake * dt)
            }
        }

        // Aerodynamic drag & rolling resistance
        val drag = 0.014f * newFwd * abs(newFwd) + 0.55f * newFwd
        newFwd = (newFwd - drag * dt).coerceIn(-18f, maxSpeedMps)

        // Steering scales smoothly with speed so car turns crisply without spinning in place
        val speedFactor = (abs(newFwd) / 14f).coerceIn(0.15f, 1.15f)
        val reverseSign = if (newFwd >= -0.3f) 1f else -1f
        val driftSteerBoost = if (input.brake > 0.2f && abs(newFwd) > 8f) 1.32f else 1f
        val turnRate = 2.45f * speedFactor * driftSteerBoost * reverseSign
        headingRad -= input.steer * turnRate * dt
        while (headingRad > PI) headingRad -= (2.0 * PI).toFloat()
        while (headingRad < -PI) headingRad += (2.0 * PI).toFloat()
        steerVisualAngle = input.steer * 0.45f

        // Lateral tire grip (lower grip during handbrake/drift)
        val grip = if (input.brake > 0.2f && abs(newFwd) > 10f) {
            car.driftGrip * 0.52f
        } else {
            car.driftGrip
        }
        val lateralRetention = (1f - grip).coerceIn(0.04f, 0.45f)
        val newLat = lateralSpeed * lateralRetention

        val nfX = -sin(headingRad)
        val nfZ = -cos(headingRad)
        val nrX = cos(headingRad)
        val nrZ = -sin(headingRad)

        velX = nfX * newFwd + nrX * newLat
        velZ = nfZ * newFwd + nrZ * newLat

        posX += velX * dt
        posZ += velZ * dt

        resolveCollisions()

        val drifting = abs(lateralSpeed) > 3.2f && totalSpeed > 9f
        lastDrifting = drifting
        if (drifting) {
            val dMeters = abs(lateralSpeed) * dt * 1.4f
            driftMetersFloat += dMeters
            runScore += (dMeters * 4f).toLong().coerceAtLeast(1L)
        } else if (totalSpeed > 22f) {
            runScore += (totalSpeed * dt * 0.4f).toLong()
        }

        val cp = CityWorld.checkpoints[checkpointIndex]
        val distToCp = hypot(posX - cp.x, posZ - cp.z)
        if (distToCp < 10.5f) {
            checkpointIndex = (checkpointIndex + 1) % CityWorld.checkpoints.size
            runCheckpoints += 1L
            val bonus = if (drifting) 350 else 250
            runScore += bonus
            earnedCredits += 60L
            lastCheckpointPoints = bonus
            checkpointSeq += 1
        }

        val nextCp = CityWorld.checkpoints[checkpointIndex]
        return PhysicsSnapshot(
            posX = posX,
            posZ = posZ,
            headingRad = headingRad,
            speedKmh = speedKmh,
            nitroCharge = nitroCharge,
            drifting = lastDrifting,
            nitroActive = lastNitroActive,
            runScore = runScore,
            runDriftMeters = driftMetersFloat.toLong(),
            runCheckpoints = runCheckpoints,
            earnedCredits = earnedCredits,
            activeCheckpointX = nextCp.x,
            activeCheckpointZ = nextCp.z,
            lastCheckpointPoints = lastCheckpointPoints,
            checkpointSeq = checkpointSeq
        )
    }

    private fun resolveCollisions() {
        val carRadius = 1.65f
        val maxX = CityWorld.HARBOR_WATER_X - 4f
        if (posX < -CityWorld.WORLD_LIMIT) {
            posX = -CityWorld.WORLD_LIMIT
            velX = abs(velX) * 0.3f
        } else if (posX > maxX) {
            posX = maxX
            velX = -abs(velX) * 0.3f
        }
        if (posZ < -CityWorld.WORLD_LIMIT) {
            posZ = -CityWorld.WORLD_LIMIT
            velZ = abs(velZ) * 0.3f
        } else if (posZ > CityWorld.WORLD_LIMIT) {
            posZ = CityWorld.WORLD_LIMIT
            velZ = -abs(velZ) * 0.3f
        }

        for (b in CityWorld.buildings) {
            val closestX = posX.coerceIn(b.minX, b.maxX)
            val closestZ = posZ.coerceIn(b.minZ, b.maxZ)
            val dx = posX - closestX
            val dz = posZ - closestZ
            val distSq = dx * dx + dz * dz
            if (distSq < carRadius * carRadius) {
                val dist = kotlin.math.sqrt(distSq)
                if (dist > 0.0001f) {
                    val nx = dx / dist
                    val nz = dz / dist
                    val overlap = carRadius - dist
                    posX += nx * overlap
                    posZ += nz * overlap
                    val vn = velX * nx + velZ * nz
                    if (vn < 0f) {
                        velX -= 1.25f * vn * nx
                        velZ -= 1.25f * vn * nz
                        velX *= 0.85f
                        velZ *= 0.85f
                    }
                } else {
                    posX = b.minX - carRadius
                    velX *= -0.3f
                }
            }
        }
    }
}
