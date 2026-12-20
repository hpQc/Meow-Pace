package com.infinite.progress.data.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentPluginPairingTest {
    @Test
    fun parsesMeowpacePairPayload() {
        val p = AgentPluginPairing.parse("meowpace://pair?host=192.168.1.5&port=8790&token=abc123")
        assertEquals("192.168.1.5", p?.host)
        assertEquals(8790, p?.port)
        assertEquals("abc123", p?.token)
        assertEquals("http://192.168.1.5:8790/api/pair", p?.pairEndpoint)
    }

    @Test
    fun parsesHttpPairUrlWithTokenQuery() {
        val p = AgentPluginPairing.parse("http://192.168.1.5:8790/api/pair?token=abc123")
        assertEquals("192.168.1.5", p?.host)
        assertEquals(8790, p?.port)
        assertEquals("abc123", p?.token)
    }

    @Test
    fun parsesHostPortHashForm() {
        val p = AgentPluginPairing.parse("192.168.1.5:8790#t=abc123")
        assertEquals("192.168.1.5", p?.host)
        assertEquals(8790, p?.port)
        assertEquals("abc123", p?.token)
    }

    @Test
    fun rejectsInvalidOrTokenlessPayload() {
        assertNull(AgentPluginPairing.parse(""))
        assertNull(AgentPluginPairing.parse("192.168.1.5:8790"))
        assertNull(AgentPluginPairing.parse("meowpace://pair?host=192.168.1.5&port=8790"))
        assertNull(AgentPluginPairing.parse("meowpace://pair?host=192.168.1.5&port=99999&token=abc"))
    }
}
