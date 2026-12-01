package com.example.engine

import kotlin.math.abs

data class BuildingBlock(
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val height: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val accentCyan: Boolean
)

data class CheckpointNode(
    val x: Float,
    val z: Float,
    val district: String
)

class ControlInput {
    @Volatile var steer: Float = 0f
    @Volatile var throttle: Float = 0f
    @Volatile var brake: Float = 0f
    @Volatile var nitro: Boolean = false
}

data class RemoteCarState(
    val userId: String,
    val driverName: String,
    val carId: String,
    val posX: Float,
    val posZ: Float,
    val headingRad: Float,
    val speedKmh: Float,
    val callout: String
)

data class PhysicsSnapshot(
    val posX: Float = 0f,
    val posZ: Float = 0f,
    val headingRad: Float = 0f,
    val speedKmh: Float = 0f,
    val nitroCharge: Float = 1f,
    val drifting: Boolean = false,
    val nitroActive: Boolean = false,
    val runScore: Long = 0L,
    val runDriftMeters: Long = 0L,
    val runCheckpoints: Long = 0L,
    val earnedCredits: Long = 0L,
    val activeCheckpointX: Float = 0f,
    val activeCheckpointZ: Float = -44f,
    val lastCheckpointPoints: Int = 0,
    val checkpointSeq: Int = 0
)

object CityWorld {
    const val WORLD_LIMIT = 188f
    const val HARBOR_WATER_X = 156f
    const val GRID_STEP = 44f
    const val ROAD_HALF_WIDTH = 8.5f

    val buildings: List<BuildingBlock> by lazy { buildCityBlocks() }

    val checkpoints: List<CheckpointNode> = listOf(
        CheckpointNode(0f, -44f, "DOWNTOWN"),
        CheckpointNode(44f, -44f, "DOWNTOWN"),
        CheckpointNode(88f, -88f, "DOWNTOWN"),
        CheckpointNode(132f, -44f, "HARBOR"),
        CheckpointNode(132f, 44f, "HARBOR"),
        CheckpointNode(88f, 88f, "HARBOR"),
        CheckpointNode(0f, 88f, "HIGHWAY"),
        CheckpointNode(-88f, 88f, "HIGHWAY"),
        CheckpointNode(-88f, 0f, "HIGHWAY"),
        CheckpointNode(-44f, -88f, "DOWNTOWN")
    )

    private fun buildCityBlocks(): List<BuildingBlock> {
        val list = mutableListOf<BuildingBlock>()
        val centers = listOf(-154f, -110f, -66f, -22f, 22f, 66f, 110f)
        for (gx in centers) {
            for (gz in centers) {
                val seed = abs((gx * 31 + gz * 17).toInt())
                // Leave central plaza open around (22, 22) / (-22, -22) slightly varied
                val halfW = 10.5f + (seed % 3) * 0.9f
                val halfD = 10.5f + ((seed / 3) % 3) * 0.9f
                val height = 16f + (seed % 9) * 5.2f
                val shade = 0.08f + (seed % 5) * 0.025f
                list.add(
                    BuildingBlock(
                        minX = gx - halfW,
                        maxX = gx + halfW,
                        minZ = gz - halfD,
                        maxZ = gz + halfD,
                        height = height,
                        r = shade,
                        g = shade + 0.02f,
                        b = shade + 0.06f,
                        accentCyan = (seed % 2 == 0)
                    )
                )
            }
        }
        return list
    }
}
