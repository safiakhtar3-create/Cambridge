package com.example

import com.example.network.BridgePacket
import com.example.network.BridgeProtocol
import com.example.network.HostStatus
import com.example.network.PacketIO
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class BridgeProtocolTest {
    @Test
    fun packetRoundTrip_preservesTypeAndPayload() {
        val outBytes = ByteArrayOutputStream()
        val dataOut = DataOutputStream(outBytes)
        val samplePayload = byteArrayOf(1, 2, 3, 42, -1)

        PacketIO.writePacket(dataOut, BridgeProtocol.CMD_OPEN_CAMERA)
        PacketIO.writePacket(dataOut, BridgeProtocol.PKT_VIDEO_FRAME, samplePayload)

        val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
        val p1 = PacketIO.readPacket(dataIn)
        val p2 = PacketIO.readPacket(dataIn)

        assertEquals(BridgeProtocol.CMD_OPEN_CAMERA, p1.type)
        assertEquals(0, p1.payload.size)
        assertEquals(BridgeProtocol.PKT_VIDEO_FRAME, p2.type)
        assertArrayEquals(samplePayload, p2.payload)
    }

    @Test
    fun hostStatusJson_roundTrip() {
        val status = HostStatus(
            cameraOpen = true,
            isFrontCamera = false,
            torchOn = true,
            hasFlash = true,
            deviceName = "Pixel 8",
            error = null
        )
        val decoded = HostStatus.fromJsonBytes(status.toJsonBytes())
        assertTrue(decoded.cameraOpen)
        assertFalse(decoded.isFrontCamera)
        assertTrue(decoded.torchOn)
        assertTrue(decoded.hasFlash)
        assertEquals("Pixel 8", decoded.deviceName)
        assertEquals(null, decoded.error)
    }
}
