package ru.routerdash.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterDataParsingTest {
    @Test fun parsesKernelLoadAverageWithoutFixedPointConversion() {
        assertEquals("0.55 / 0.33 / 0.44", parseLoadAverage("0.55 0.33 0.44 1/120 1234"))
    }
    @Test fun rejectsInvalidLoadAverage() {
        assertNull(parseLoadAverage("not available"))
        assertNull(parseLoadAverage("0.1 0.2"))
    }
    @Test fun parsesThermalValuesInMillidegreesAndDegrees() {
        assertEquals(54.25, parseTemperatureC("54250")!!, 0.001)
        assertEquals(54.25, parseTemperatureC("54.25")!!, 0.001)
        assertNull(parseTemperatureC("999999"))
    }
    @Test fun unwrapsNestedServiceInventoryAndKeepsAllServices() {
        val rc = JSONObject("""{"result":{"dnsmasq":{"running":true,"enabled":true},"rpcd":{"running":true},"aria2":{"running":false}}}""")
        val init = JSONObject("""{"services":{"avahi-daemon":{"enabled":true},"dnsmasq":{"enabled":true}}}""")
        val merged = normalizeServiceInventory(rc, init)
        assertEquals(4, merged.length())
        assertEquals(true, merged.getJSONObject("dnsmasq").getBoolean("running"))
        assertEquals(true, merged.getJSONObject("avahi-daemon").getBoolean("enabled"))
    }
    @Test fun vpnDiagnosticsUseMarkersExpectedByScreen() {
        assertEquals(
            "VPN_PROCESSES\\ntailscaled\\nTAILSCALE_STATUS\\n100.64.0.1\\nTAILSCALE_IP\\n100.64.0.1\\n" +
                "SING_BOX_VERSION\\nsing-box version 1.0\\nTUNNEL_INTERFACES\\ntailscale0\\n" +
                "VPN_PROCESS_STATS\\nPID %CPU COMMAND\\n10 1.0 tailscaled\\nROUTES\\n100.64.0.0/10\\nVPN_LOGS\\n",
            formatVpnDiagnostics(
                processes = "tailscaled",
                tailscaleStatus = "100.64.0.1",
                tailscaleIp = "100.64.0.1",
                singBoxVersion = "sing-box version 1.0",
                tunnelInterfaces = "tailscale0",
                processStats = "PID %CPU COMMAND\\n10 1.0 tailscaled",
                routes = "100.64.0.0/10",
                logs = ""
            )
        )
    }

}
