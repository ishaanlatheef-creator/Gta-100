package com.example.engine

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.data.model.CameraMode
import com.example.data.model.CarSpec
import com.example.data.model.GraphicsMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MetroGlRenderer(
    private val controlInput: ControlInput,
    private val onTelemetrySample: (PhysicsSnapshot, Int) -> Unit
) : GLSurfaceView.Renderer {

    private val physics = VehiclePhysics()

    @Volatile var currentCar: CarSpec = CarSpec.CATALOG.first()
    @Volatile var graphicsMode: GraphicsMode = GraphicsMode.BALANCED
    @Volatile var cameraMode: CameraMode = CameraMode.CHASE
    @Volatile var remoteCars: List<RemoteCarState> = emptyList()

    private var program = 0
    private var posHandle = 0
    private var normHandle = 0
    private var mvpHandle = 0
    private var modelHandle = 0
    private var colorHandle = 0
    private var emissiveHandle = 0
    private var camPosHandle = 0
    private var fogDensityHandle = 0

    private lateinit var cubeBuffer: FloatBuffer

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var camX = 0f
    private var camY = 5.5f
    private var camZ = 12f
    private var camInitialized = false

    private var lastFrameNs = System.nanoTime()
    private var fpsWindowStartNs = System.nanoTime()
    private var framesInWindow = 0
    private var currentFps = 60
    private var lastUiDispatchMs = 0L
    private var pulseTime = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.03f, 0.05f, 0.11f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, vs)
            GLES30.glAttachShader(it, fs)
            GLES30.glLinkProgram(it)
        }

        posHandle = GLES30.glGetAttribLocation(program, "aPosition")
        normHandle = GLES30.glGetAttribLocation(program, "aNormal")
        mvpHandle = GLES30.glGetUniformLocation(program, "uMVP")
        modelHandle = GLES30.glGetUniformLocation(program, "uModel")
        colorHandle = GLES30.glGetUniformLocation(program, "uColor")
        emissiveHandle = GLES30.glGetUniformLocation(program, "uEmissive")
        camPosHandle = GLES30.glGetUniformLocation(program, "uCamPos")
        fogDensityHandle = GLES30.glGetUniformLocation(program, "uFogDensity")

        cubeBuffer = ByteBuffer.allocateDirect(CUBE_VERTS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(CUBE_VERTS)
                position(0)
            }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 58f, ratio, 0.4f, 320f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val frameStartNs = System.nanoTime()
        val dt = ((frameStartNs - lastFrameNs) / 1_000_000_000.0f).coerceIn(0.004f, 0.05f)
        lastFrameNs = frameStartNs
        pulseTime += dt

        val snap = physics.step(dt, controlInput, currentCar)

        framesInWindow++
        if (frameStartNs - fpsWindowStartNs >= 500_000_000L) {
            currentFps = ((framesInWindow * 1_000_000_000L) / (frameStartNs - fpsWindowStartNs)).toInt()
                .coerceIn(1, 120)
            framesInWindow = 0
            fpsWindowStartNs = frameStartNs
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastUiDispatchMs >= 65L) {
            lastUiDispatchMs = nowMs
            onTelemetrySample(snap, currentFps)
        }

        updateCamera(snap, dt)

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(program)

        cubeBuffer.position(0)
        GLES30.glEnableVertexAttribArray(posHandle)
        GLES30.glVertexAttribPointer(posHandle, 3, GLES30.GL_FLOAT, false, 24, cubeBuffer)

        cubeBuffer.position(3)
        GLES30.glEnableVertexAttribArray(normHandle)
        GLES30.glVertexAttribPointer(normHandle, 3, GLES30.GL_FLOAT, false, 24, cubeBuffer)

        val mode = graphicsMode
        val fogDensity = when (mode) {
            GraphicsMode.BATTERY -> 0.011f
            GraphicsMode.BALANCED -> 0.0075f
            GraphicsMode.ULTRA -> 0.0052f
        }
        GLES30.glUniform3f(camPosHandle, camX, camY, camZ)
        GLES30.glUniform1f(fogDensityHandle, fogDensity)

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // 1. Ground Asphalt Plane
        drawBox(0f, -0.5f, 0f, 440f, 1f, 440f, 0f, 0.06f, 0.07f, 0.10f, 0.0f)

        // 2. Harbor Waterfront Ocean Strip
        drawBox(195f, -0.45f, 0f, 75f, 1f, 440f, 0f, 0.02f, 0.18f, 0.34f, 0.22f)

        // 3. Road Grid & Glowing Lane Markers
        val drawDist = mode.drawDistance
        for (grid in -176..132 step 44) {
            val gf = grid.toFloat()
            if (hypot(gf - snap.posX, 0f) < drawDist + 140f) {
                // North-South road stripe dashes
                for (zDash in -176..176 step 16) {
                    if (hypot(gf - snap.posX, zDash - snap.posZ) < drawDist) {
                        drawBox(gf, 0.02f, zDash.toFloat(), 0.35f, 0.04f, 5.5f, 0f, 0.0f, 0.85f, 1.0f, 0.75f)
                    }
                }
            }
            if (hypot(0f, gf - snap.posZ) < drawDist + 140f) {
                for (xDash in -176..132 step 16) {
                    if (hypot(xDash - snap.posX, gf - snap.posZ) < drawDist) {
                        drawBox(xDash.toFloat(), 0.02f, gf, 5.5f, 0.04f, 0.35f, 0f, 1.0f, 0.62f, 0.1f, 0.65f)
                    }
                }
            }
        }

        // 4. City Skyscrapers within draw distance
        for (b in CityWorld.buildings) {
            val cx = (b.minX + b.maxX) * 0.5f
            val cz = (b.minZ + b.maxZ) * 0.5f
            if (hypot(cx - snap.posX, cz - snap.posZ) > drawDist) continue

            val sx = b.maxX - b.minX
            val sz = b.maxZ - b.minZ
            drawBox(cx, b.height * 0.5f, cz, sx, b.height, sz, 0f, b.r, b.g, b.b, 0.05f)

            // Lit neon crown & mid-tower skybridge accent band
            val ar = if (b.accentCyan) 0.0f else 1.0f
            val ag = if (b.accentCyan) 0.88f else 0.55f
            val ab = if (b.accentCyan) 1.0f else 0.05f
            drawBox(cx, b.height - 0.8f, cz, sx + 0.3f, 0.9f, sz + 0.3f, 0f, ar, ag, ab, 0.95f)
            if (mode != GraphicsMode.BATTERY) {
                drawBox(cx, b.height * 0.45f, cz, sx + 0.15f, 0.45f, sz + 0.15f, 0f, ar, ag, ab, 0.6f)
            }
        }

        // 5. Active Checkpoint Beacon
        val cpPulse = 0.85f + 0.15f * sin(pulseTime * 5f)
        drawBox(snap.activeCheckpointX, 14f, snap.activeCheckpointZ, 1.6f * cpPulse, 28f, 1.6f * cpPulse, pulseTime * 1.4f, 0.0f, 0.92f, 1.0f, 1.0f)
        drawBox(snap.activeCheckpointX, 0.15f, snap.activeCheckpointZ, 11f, 0.2f, 11f, pulseTime * 0.8f, 1.0f, 0.6f, 0.0f, 0.7f)

        // 6. Player Car
        drawSportsCar(
            x = snap.posX,
            z = snap.posZ,
            headingRad = snap.headingRad,
            steerAngle = physics.steerVisualAngle,
            car = currentCar,
            braking = controlInput.brake > 0.15f,
            nitroActive = snap.nitroActive
        )

        // 7. Live Multiplayer Rival Cars
        for (remote in remoteCars) {
            if (hypot(remote.posX - snap.posX, remote.posZ - snap.posZ) < drawDist) {
                drawSportsCar(
                    x = remote.posX,
                    z = remote.posZ,
                    headingRad = remote.headingRad,
                    steerAngle = 0f,
                    car = CarSpec.byId(remote.carId),
                    braking = false,
                    nitroActive = remote.speedKmh > 190f
                )
            }
        }

        GLES30.glDisableVertexAttribArray(posHandle)
        GLES30.glDisableVertexAttribArray(normHandle)

        // Battery-efficient frame pacing
        val targetFrameNs = 1_000_000_000L / mode.targetFps.toLong()
        val elapsedNs = System.nanoTime() - frameStartNs
        val sleepMs = (targetFrameNs - elapsedNs) / 1_000_000L
        if (sleepMs > 1L) {
            try {
                Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun updateCamera(snap: PhysicsSnapshot, dt: Float) {
        val fwdX = -sin(snap.headingRad)
        val fwdZ = -cos(snap.headingRad)

        val targetCamX: Float
        val targetCamY: Float
        val targetCamZ: Float
        val lookX: Float
        val lookY: Float
        val lookZ: Float

        when (cameraMode) {
            CameraMode.CHASE -> {
                val dist = 10.5f + (snap.speedKmh / 240f) * 2.5f
                targetCamX = snap.posX - fwdX * dist
                targetCamY = 4.2f
                targetCamZ = snap.posZ - fwdZ * dist
                lookX = snap.posX + fwdX * 12f
                lookY = 1.4f
                lookZ = snap.posZ + fwdZ * 12f
            }
            CameraMode.HOOD -> {
                targetCamX = snap.posX + fwdX * 0.9f
                targetCamY = 1.65f
                targetCamZ = snap.posZ + fwdZ * 0.9f
                lookX = snap.posX + fwdX * 26f
                lookY = 1.2f
                lookZ = snap.posZ + fwdZ * 26f
            }
            CameraMode.AERIAL -> {
                targetCamX = snap.posX - fwdX * 14f
                targetCamY = 26f
                targetCamZ = snap.posZ - fwdZ * 14f
                lookX = snap.posX + fwdX * 6f
                lookY = 0f
                lookZ = snap.posZ + fwdZ * 6f
            }
        }

        if (!camInitialized) {
            camX = targetCamX
            camY = targetCamY
            camZ = targetCamZ
            camInitialized = true
        } else {
            val lerp = (dt * if (cameraMode == CameraMode.HOOD) 24f else 8.5f).coerceIn(0.05f, 1f)
            camX += (targetCamX - camX) * lerp
            camY += (targetCamY - camY) * lerp
            camZ += (targetCamZ - camZ) * lerp
        }

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookX, lookY, lookZ, 0f, 1f, 0f)
    }

    private fun drawSportsCar(
        x: Float,
        z: Float,
        headingRad: Float,
        steerAngle: Float,
        car: CarSpec,
        braking: Boolean,
        nitroActive: Boolean
    ) {
        val deg = Math.toDegrees(headingRad.toDouble()).toFloat()
        val fwdX = -sin(headingRad)
        val fwdZ = -cos(headingRad)
        val rightX = cos(headingRad)
        val rightZ = -sin(headingRad)

        // Main lower body chassis
        drawBox(x, 0.58f, z, 2.0f, 0.55f, 4.3f, deg, car.bodyColorRgb[0], car.bodyColorRgb[1], car.bodyColorRgb[2], 0.18f)
        // Aerodynamic cabin
        drawBox(x - fwdX * 0.25f, 1.05f, z - fwdZ * 0.25f, 1.55f, 0.48f, 2.1f, deg, 0.08f, 0.11f, 0.17f, 0.08f)
        // Rear carbon wing
        drawBox(x - fwdX * 1.9f, 1.05f, z - fwdZ * 1.9f, 1.95f, 0.12f, 0.45f, deg, car.accentColorRgb[0], car.accentColorRgb[1], car.accentColorRgb[2], 0.55f)

        // 4 Wheels
        val wheelOffsets = listOf(
            Triple(-0.98f, 1.35f, true),
            Triple(0.98f, 1.35f, true),
            Triple(-0.98f, -1.35f, false),
            Triple(0.98f, -1.35f, false)
        )
        for ((rx, fz, isFront) in wheelOffsets) {
            val wx = x + rightX * rx + fwdX * fz
            val wz = z + rightZ * rx + fwdZ * fz
            val wDeg = deg + if (isFront) Math.toDegrees(steerAngle.toDouble()).toFloat() else 0f
            drawBox(wx, 0.34f, wz, 0.34f, 0.68f, 0.68f, wDeg, 0.12f, 0.13f, 0.16f, 0.0f)
        }

        // Dual Headlights
        for (rx in listOf(-0.68f, 0.68f)) {
            val hx = x + rightX * rx + fwdX * 2.16f
            val hz = z + rightZ * rx + fwdZ * 2.16f
            drawBox(hx, 0.60f, hz, 0.38f, 0.18f, 0.1f, deg, 0.75f, 0.98f, 1.0f, 1.0f)
        }

        // Dual Taillights / Brake glow
        val tailEmissive = if (braking) 1.0f else 0.55f
        for (rx in listOf(-0.68f, 0.68f)) {
            val tx = x + rightX * rx - fwdX * 2.16f
            val tz = z + rightZ * rx - fwdZ * 2.16f
            drawBox(tx, 0.62f, tz, 0.44f, 0.18f, 0.1f, deg, 1.0f, 0.12f, 0.25f, tailEmissive)
        }

        // Nitro exhaust flame
        if (nitroActive) {
            val nx = x - fwdX * 2.55f
            val nz = z - fwdZ * 2.55f
            val flameLen = 0.9f + 0.3f * sin(pulseTime * 35f)
            drawBox(nx, 0.45f, nz, 0.55f, 0.25f, flameLen, deg, 0.0f, 0.90f, 1.0f, 1.0f)
        }
    }

    private fun drawBox(
        tx: Float,
        ty: Float,
        tz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        rotYDeg: Float,
        r: Float,
        g: Float,
        b: Float,
        emissive: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, tx, ty, tz)
        if (rotYDeg != 0f) {
            Matrix.rotateM(modelMatrix, 0, rotYDeg, 0f, 1f, 0f)
        }
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        GLES30.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(modelHandle, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(colorHandle, r, g, b)
        GLES30.glUniform1f(emissiveHandle, emissive)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 36)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            uniform mat4 uMVP;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vWorldNormal;
            void main() {
                vec4 world = uModel * vec4(aPosition, 1.0);
                vWorldPos = world.xyz;
                vWorldNormal = mat3(uModel) * aNormal;
                gl_Position = uMVP * vec4(aPosition, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vWorldNormal;
            uniform vec3 uColor;
            uniform float uEmissive;
            uniform vec3 uCamPos;
            uniform float uFogDensity;
            out vec4 fragColor;
            void main() {
                vec3 n = normalize(vWorldNormal);
                vec3 sunDir = normalize(vec3(-0.45, 0.72, -0.52));
                float diff = max(dot(n, sunDir), 0.0);
                vec3 skyAmbient = vec3(0.22, 0.28, 0.44);
                vec3 sunTint = vec3(1.0, 0.74, 0.48) * diff * 0.85;
                vec3 lit = uColor * (skyAmbient + sunTint) + uColor * uEmissive;
                float dist = length(vWorldPos - uCamPos);
                float fog = clamp(1.0 - exp(-pow(dist * uFogDensity, 1.6)), 0.0, 1.0);
                vec3 fogColor = vec3(0.04, 0.06, 0.13);
                fragColor = vec4(mix(lit, fogColor, fog), 1.0);
            }
        """

        // 36 vertices (pos xyz + normal xyz) for unit cube [-0.5..0.5]
        private val CUBE_VERTS = floatArrayOf(
            // Front (+Z)
            -0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
             0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
             0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
            -0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
             0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
            -0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
            // Back (-Z)
             0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
            -0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
            -0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
             0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
            -0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
             0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
            // Left (-X)
            -0.5f, -0.5f, -0.5f, -1f,  0f,  0f,
            -0.5f, -0.5f,  0.5f, -1f,  0f,  0f,
            -0.5f,  0.5f,  0.5f, -1f,  0f,  0f,
            -0.5f, -0.5f, -0.5f, -1f,  0f,  0f,
            -0.5f,  0.5f,  0.5f, -1f,  0f,  0f,
            -0.5f,  0.5f, -0.5f, -1f,  0f,  0f,
            // Right (+X)
             0.5f, -0.5f,  0.5f,  1f,  0f,  0f,
             0.5f, -0.5f, -0.5f,  1f,  0f,  0f,
             0.5f,  0.5f, -0.5f,  1f,  0f,  0f,
             0.5f, -0.5f,  0.5f,  1f,  0f,  0f,
             0.5f,  0.5f, -0.5f,  1f,  0f,  0f,
             0.5f,  0.5f,  0.5f,  1f,  0f,  0f,
            // Top (+Y)
            -0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
             0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
             0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
            -0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
             0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
            -0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
            // Bottom (-Y)
            -0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
             0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
             0.5f, -0.5f,  0.5f,  0f, -1f,  0f,
            -0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
             0.5f, -0.5f,  0.5f,  0f, -1f,  0f,
            -0.5f, -0.5f,  0.5f,  0f, -1f,  0f
        )
    }
}
