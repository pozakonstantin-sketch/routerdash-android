package ru.routerdash.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterDataParsingTest {
    @Test fun parsesLogreadSyslogPrioritiesAndWeekdayTimestamp() {
        val error = parseLogLine("Sat Dec 27 14:05:11 2026 daemon.err dnsmasq: failed to read lease")
        assertEquals("error", error.getString("priority"))
        assertEquals("Sat Dec 27 14:05:11 2026", error.getString("time"))

        val warning = parseLogLine("Dec 27 14:06:12 daemon.warn netifd: interface retry")
        assertEquals("warning", warning.getString("priority"))
        assertEquals("Dec 27 14:06:12", warning.getString("time"))
    }

    @Test fun parsesNumericKernelLogPriority() {
        assertEquals("error", parseLogLine("<3>kernel: denied access").getString("priority"))
        assertEquals("warning", parseLogLine("<4>kernel: retrying").getString("priority"))
        assertEquals("info", parseLogLine("<6>kernel: ready").getString("priority"))
    }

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
            "VPN_PROCESSES\ntailscaled\nTAILSCALE_STATUS\n100.64.0.1\nTAILSCALE_IP\n100.64.0.1\n" +
                "SING_BOX_VERSION\nsing-box version 1.0\nTUNNEL_INTERFACES\ntailscale0\n" +
                "VPN_PROCESS_STATS\nPID %CPU COMMAND\n10 1.0 tailscaled\nROUTES\n100.64.0.0/10\nVPN_LOGS\nDec 26 tailscaled: peer connected",
            formatVpnDiagnostics(
                processes = "tailscaled",
                tailscaleStatus = "100.64.0.1",
                tailscaleIp = "100.64.0.1",
                singBoxVersion = "sing-box version 1.0",
                tunnelInterfaces = "tailscale0",
                processStats = "PID %CPU COMMAND\n10 1.0 tailscaled",
                routes = "100.64.0.0/10",
                logs = "Dec 26 tailscaled: peer connected"
            )
        )
    }

    @Test fun extractsTopRowsWhenCpuColumnExistsWithoutMemoryColumn() {
        val top = """PID USER %CPU COMMAND
10 root 0.3 dnsmasq
11 root 0.0 netifd"""
        assertEquals(
            listOf("10 root 0.3 dnsmasq", "11 root 0.0 netifd"),
            extractTopProcessRows(top)
        )
    }

    @Test fun extractsServiceCpuAndResidentMemoryFromDiagnostics() {
        val output = """top
PID USER PR NI VIRT RES SHR S %CPU %MEM TIME+ COMMAND
123 root 20 0 1000 512 100 S 1.2 0.1 0:00 dnsmasq
--ROUTERDASH-PS--
PID COMM RSS
123 dnsmasq 512"""
        val usage = processUsage(output, "dnsmasq")
        assertEquals("1.2", usage?.first)
        assertEquals("512.0 КБ", usage?.second)
    }


    @Test fun mergesLuCIMountsWithFilesystemUsageWithoutDuplicates() {
        val mounts = JSONArray().put(
            JSONObject().put("device", "/dev/sda1").put("mount", "/mnt/sda")
                .put("size", 0).put("used", 0).put("avail", 0)
        ).put(
            JSONObject().put("device", "overlayfs:/overlay").put("mount", "/overlay")
                .put("size", 80L * 1024L * 1024L).put("used", 60L * 1024L * 1024L)
                .put("avail", 20L * 1024L * 1024L)
        )
        val df = JSONArray().put(
            JSONObject().put("device", "/dev/sda1").put("mount", "/mnt/sda")
                .put("size", 233L * 1024L * 1024L * 1024L)
                .put("used", 190L * 1024L * 1024L * 1024L)
                .put("avail", 43L * 1024L * 1024L * 1024L)
        )
        val merged = mergeMountMetrics(mounts, df)
        assertEquals(2, merged.length())
        val ssd = (0 until merged.length()).mapNotNull { merged.optJSONObject(it) }
            .first { it.optString("mount") == "/mnt/sda" }
        assertEquals(233L * 1024L * 1024L * 1024L, ssd.optLong("size"))
        assertEquals(190L * 1024L * 1024L * 1024L, ssd.optLong("used"))
        val overlay = (0 until merged.length()).mapNotNull { merged.optJSONObject(it) }
            .first { it.optString("mount") == "/overlay" }
        assertEquals(60L * 1024L * 1024L, overlay.optLong("used"))
    }

    @Test fun findsDhcpLeaseArrayInsideNestedRpcResponse() {
        val response = JSONObject(
            """{"unrelated":{"items":[{"wrong":true}]},"result":{"data":{"dhcp_leases":[{"ipaddr":"192.168.1.20","macaddr":"AA:BB:CC:DD:EE:FF"}]}}}"""
        )
        val leases = findArrayDeep(response, listOf("dhcp_leases", "leases", "results", "entries"))
        assertEquals(1, leases.length())
        assertEquals("192.168.1.20", leases.getJSONObject(0).getString("ipaddr"))
    }

    @Test fun mergesTopCpuAndPsResidentMemoryByPid() {
        val output = """PID USER PR NI VIRT RES SHR S %CPU %MEM TIME+ COMMAND
123 root 20 0 1000 512 100 S 1.2 0.1 0:00 dnsmasq
124 root 20 0 1000 128 64 S 0.2 0.0 0:00 netifd
--ROUTERDASH-PS--
PID COMM RSS
123 dnsmasq 1024
124 netifd 128
125 crond 256"""
        val processes = parseProcessMetrics(output)
        assertEquals(3, processes.size)
        val dnsmasq = processes.first { it.pid == "123" }
        assertEquals("dnsmasq", dnsmasq.name)
        assertEquals(1.2, dnsmasq.cpuPercent!!, 0.001)
        assertEquals(1024L, dnsmasq.memoryKb)
        val crond = processes.first { it.pid == "125" }
        assertEquals("crond", crond.name)
        assertNull(crond.cpuPercent)
        assertEquals(256L, crond.memoryKb)
    }

    @Test fun parsesResidentMemoryFromTopWhenPsRssIsUnavailable() {
        val output = """PID USER PR NI VIRT RES SHR S %CPU %MEM TIME+ COMMAND
321 root 20 0 2048 1M 128 S 2.5 0.2 0:00 hostapd"""
        val process = parseProcessMetrics(output).single()
        assertEquals("321", process.pid)
        assertEquals("hostapd", process.name)
        assertEquals(2.5, process.cpuPercent!!, 0.001)
        assertEquals(1024L, process.memoryKb)
    }


    @Test fun parsesBusyBoxTopAndPsCommandLineLayouts() {
        val output = """top - 14:32:01 up 3 days,  load average: 0.20, 0.18, 0.11
PID  PPID USER     STAT   VSZ %VSZ %CPU COMMAND
3010 1    root     S     120m  8.0  0.7 /usr/sbin/tailscaled --state=/var/lib/tailscale
3020 1    root     S      12m  0.8  0.1 /usr/sbin/dnsmasq -k
--ROUTERDASH-PS--
PID RSS COMMAND
3010 18432 /usr/sbin/tailscaled --state=/var/lib/tailscale
3020 2048 /usr/sbin/dnsmasq -k"""
        val processes = parseProcessMetrics(output)
        assertEquals(2, processes.size)
        val tailscale = processes.first { it.pid == "3010" }
        assertEquals("/usr/sbin/tailscaled --state=/var/lib/tailscale", tailscale.name)
        assertEquals(0.7, tailscale.cpuPercent!!, 0.001)
        assertEquals(18432L, tailscale.memoryKb)
        val dnsmasq = processes.first { it.pid == "3020" }
        assertEquals("/usr/sbin/dnsmasq -k", dnsmasq.name)
        assertEquals(2048L, dnsmasq.memoryKb)
    }

    @Test fun parsesBusyBoxPsCommLayoutWhenCommandIsNotPresent() {
        val output = """PID USER       VSZ STAT COMMAND
3010 root     120m S    tailscaled
--ROUTERDASH-PS--
PID COMM RSS
3010 tailscaled 18432"""
        val process = parseProcessMetrics(output).single()
        assertEquals("3010", process.pid)
        assertEquals("tailscaled", process.name)
        assertEquals(18432L, process.memoryKb)
    }

    @Test fun fillsMissingProcessRssFromProcStatusWhenBusyBoxPsOmitsIt() {
        val output = """PID USER VSZ STAT COMMAND
3010 root 120m S tailscaled
--ROUTERDASH-PROC--
PID RSS NAME
3010 18432 tailscaled
3020 2048 dnsmasq"""
        val processes = parseProcessMetrics(output)
        assertEquals(2, processes.size)
        val tailscale = processes.first { it.pid == "3010" }
        assertEquals("tailscaled", tailscale.name)
        assertEquals(18432L, tailscale.memoryKb)
        val dnsmasq = processes.first { it.pid == "3020" }
        assertEquals("dnsmasq", dnsmasq.name)
        assertEquals(2048L, dnsmasq.memoryKb)
        assertNull(dnsmasq.cpuPercent)
    }

    @Test fun procStatusMemoryPreservesNamesContainingSpaces() {
        val output = """PID RSS NAME
4100 768 process with spaces"""
        val process = parseProcessMetrics("PID USER %CPU COMMAND\n4100 root 0.4 process with spaces\n--ROUTERDASH-PS--\nPID USER VSZ STAT COMMAND\n4100 root 10m S process\n--ROUTERDASH-PROC--\n" + output)
            .single()
        assertEquals("process with spaces", process.name)
        assertEquals(768L, process.memoryKb)
        assertEquals(0.4, process.cpuPercent!!, 0.001)
    }

    @Test fun serviceCardsUseProcStatusRssWhenPsHasNoRssColumn() {
        val output = """PID USER %CPU COMMAND
3010 root 0.7 /usr/sbin/tailscaled --state=/var/lib/tailscale
--ROUTERDASH-PS--
PID USER VSZ STAT COMMAND
3010 root 120m S /usr/sbin/tailscaled
--ROUTERDASH-PROC--
PID RSS NAME
3010 18432 tailscaled"""
        val usage = processUsage(output, "tailscaled")
        assertEquals("0.7", usage?.first)
        assertEquals("18.0 МБ", usage?.second)
    }

    @Test fun extractsOnlyNumericPidsFromBusyBoxPsOutput() {
        val ps = """PID USER VSZ STAT COMMAND
3010 root 120m S tailscaled
3020 root 12m S dnsmasq
not-a-pid root 1m S ignored"""
        assertEquals(listOf("3010", "3020"), extractProcessIds(ps))
    }

}
