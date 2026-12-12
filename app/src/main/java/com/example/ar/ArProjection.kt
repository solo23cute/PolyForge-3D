package com.example.ar

import kotlin.math.cos
import kotlin.math.sin

/**
 * Small column-major 4x4 matrix helpers for projecting the mesh through the
 * ARCore camera matrices. Column-major order matches ARCore/OpenGL.
 */
object ArProjection {

    fun multiply(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        for (col in 0 until 4) {
            val colOff = col * 4
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += a[k * 4 + row] * b[colOff + k]
                }
                out[colOff + row] = sum
            }
        }
        return out
    }

    fun translation(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f
    )

    fun scale(value: Float): FloatArray = floatArrayOf(
        value, 0f, 0f, 0f,
        0f, value, 0f, 0f,
        0f, 0f, value, 0f,
        0f, 0f, 0f, 1f
    )

    fun rotationY(radians: Float): FloatArray {
        val c = cos(radians)
        val s = sin(radians)
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f
        )
    }

    /**
     * Projects a point. Returns [screenX, screenY, ndcZ, w].
     * A w of zero or less means the point is behind the camera.
     */
    fun project(
        matrix: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        width: Float,
        height: Float
    ): FloatArray = FloatArray(4).also {
        projectInto(matrix, x, y, z, width, height, it)
    }

    /** Allocation-free variant that writes [screenX, screenY, ndcZ, w] into [out]. */
    fun projectInto(
        matrix: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        width: Float,
        height: Float,
        out: FloatArray
    ) {
        val cx = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12]
        val cy = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13]
        val cz = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14]
        val cw = matrix[3] * x + matrix[7] * y + matrix[11] * z + matrix[15]
        if (cw <= 0.0001f) {
            out[0] = 0f
            out[1] = 0f
            out[2] = 1f
            out[3] = cw
            return
        }
        out[0] = ((cx / cw) * 0.5f + 0.5f) * width
        out[1] = (1f - ((cy / cw) * 0.5f + 0.5f)) * height
        out[2] = cz / cw
        out[3] = cw
    }

    /** Rotates a normal around Y by the same yaw as the model. */
    fun rotateNormalY(nx: Float, ny: Float, nz: Float, yawRadians: Float): FloatArray {
        val c = cos(yawRadians)
        val s = sin(yawRadians)
        return floatArrayOf(nx * c + nz * s, ny, -nx * s + nz * c)
    }
}
