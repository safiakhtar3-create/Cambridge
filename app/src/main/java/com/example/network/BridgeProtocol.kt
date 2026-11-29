package com.example.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

object BridgeProtocol {
    const val DEFAULT_PORT = 55889
    const val NSD_SERVICE_TYPE = "_cambridge._tcp."
    const val NSD_SERVICE_NAME_PREFIX = "CamBridge"

    // Client -> Host commands
    const val CMD_OPEN_CAMERA: Byte = 0x01
    const val CMD_CLOSE_CAMERA: Byte = 0x02
    const val CMD_CAPTURE_PHOTO: Byte = 0x03
    const val CMD_SWITCH_CAMERA: Byte = 0x04
    const val CMD_TOGGLE_TORCH: Byte = 0x05
    const val CMD_PING: Byte = 0x06
    const val CMD_CLIENT_HELLO: Byte = 0x07

    // Host -> Client packets
    const val PKT_STATUS: Byte = 0x10
    const val PKT_VIDEO_FRAME: Byte = 0x11
    const val PKT_CAPTURED_PHOTO: Byte = 0x12
    const val PKT_PONG: Byte = 0x13

    private const val MAX_PAYLOAD_BYTES = 32 * 1024 * 1024 // 32 MB safety limit
}

data class BridgePacket(
    val type: Byte,
    val payload: ByteArray = ByteArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BridgePacket) return false
        return type == other.type && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type.toInt()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

data class HostStatus(
    val cameraOpen: Boolean = false,
    val isFrontCamera: Boolean = false,
    val torchOn: Boolean = false,
    val hasFlash: Boolean = false,
    val deviceName: String = "",
    val error: String? = null
) {
    fun toJsonBytes(): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeBoolean(cameraOpen)
            out.writeBoolean(isFrontCamera)
            out.writeBoolean(torchOn)
            out.writeBoolean(hasFlash)
            out.writeUTF(deviceName)
            out.writeBoolean(error != null)
            if (error != null) {
                out.writeUTF(error)
            }
        }
        return baos.toByteArray()
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): HostStatus {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val cameraOpen = input.readBoolean()
                val isFrontCamera = input.readBoolean()
                val torchOn = input.readBoolean()
                val hasFlash = input.readBoolean()
                val deviceName = input.readUTF().ifBlank { "Camera Phone" }
                val hasError = input.readBoolean()
                val error = if (hasError) input.readUTF() else null
                return HostStatus(
                    cameraOpen = cameraOpen,
                    isFrontCamera = isFrontCamera,
                    torchOn = torchOn,
                    hasFlash = hasFlash,
                    deviceName = deviceName,
                    error = error
                )
            }
        }
    }
}

object PacketIO {
    @Throws(IOException::class)
    fun writePacket(output: DataOutputStream, type: Byte, payload: ByteArray = ByteArray(0)) {
        output.writeByte(type.toInt())
        output.writeInt(payload.size)
        if (payload.isNotEmpty()) {
            output.write(payload)
        }
        output.flush()
    }

    @Throws(IOException::class)
    fun readPacket(input: DataInputStream): BridgePacket {
        val type = input.readByte()
        val length = input.readInt()
        if (length < 0 || length > 32 * 1024 * 1024) {
            throw IOException("Invalid packet length: $length")
        }
        val payload = ByteArray(length)
        if (length > 0) {
            input.readFully(payload)
        }
        return BridgePacket(type, payload)
    }
}
