package com.skywing.desktop

import com.skywing.desktop.automation.M4Addresses
import com.skywing.desktop.network.DriveAddress
import com.skywing.desktop.network.DriveAddresses
import kotlin.test.Test
import kotlin.test.assertEquals

class DriveAddressTest {
    @Test
    fun everyAddressCaseParses() {
        for (case in M4Addresses.cases) {
            assertEquals(case.expected, DriveAddresses.parse(case.typed), "typed: '${case.typed}'")
        }
    }

    @Test
    fun aTypedFolderBecomesItsShare() {
        assertEquals(DriveAddress("192.0.2.10", "Videos"), DriveAddresses.parse("\\\\192.0.2.10\\Videos\\Films"))
        assertEquals("\\\\192.0.2.10\\Videos", DriveAddresses.parse("\\\\192.0.2.10\\Videos\\Films")?.root)
        assertEquals(null, DriveAddresses.parse("192.0.2.10")?.root)
    }
}
