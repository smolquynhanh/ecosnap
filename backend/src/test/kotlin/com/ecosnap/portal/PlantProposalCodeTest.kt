package com.ecosnap.portal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlantProposalCodeTest {
    private val codeRule = Regex("^[a-zA-Z0-9_]{2,50}$")

    @Test
    fun `proposal code encodes partner and matches plant code constraint`() {
        val code = PlantProposalCode.forProposal(42L, "Cây Kim Ngân Đỏ rất rất rất rất rất dài tên")
        assertTrue(code.matches(codeRule), code)
        assertTrue(code.startsWith("prop_p42_cay_kim_ngan_do"), code)
        assertTrue(PlantProposalCode.isProposal(code))
        assertEquals(42L, PlantProposalCode.partnerOf(code))
    }

    @Test
    fun `approved code is a normal code without proposal prefix`() {
        val code = PlantProposalCode.forApproved("Lưỡi hổ")
        assertTrue(code.matches(codeRule), code)
        assertTrue(code.startsWith("luoi_ho_"), code)
        assertFalse(PlantProposalCode.isProposal(code))
        assertNull(PlantProposalCode.partnerOf(code))
    }

    @Test
    fun `seed codes are never treated as proposals`() {
        listOf("sen_da", "luoi_ho", "prop", "property_plant", "propagation_1").forEach {
            assertFalse(PlantProposalCode.isProposal(it), it)
        }
    }

    @Test
    fun `name without letters falls back to plant slug`() {
        val code = PlantProposalCode.forProposal(1L, "!!!")
        assertTrue(code.startsWith("prop_p1_plant_"), code)
        assertTrue(code.matches(codeRule), code)
    }
}
