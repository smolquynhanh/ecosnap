package com.mobile.ecosnap

import com.mobile.ecosnap.core.config.AppConfig
import com.mobile.ecosnap.core.data.AuthResponseDto
import com.mobile.ecosnap.core.model.ErrorEnvelope
import com.mobile.ecosnap.core.network.NetworkClient
import com.google.zxing.oned.Code128Writer
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantLabelPdfGenerator
import com.mobile.ecosnap.core.util.QrCodeGenerator
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.ui.partner.PartnerStockFragment
import com.mobile.ecosnap.ui.partner.PlantEditActivity
import com.mobile.ecosnap.ui.partner.RedeemResultActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreAndAuthUnitTest {
    @Test
    fun loadsEveryInventoryPage() = kotlinx.coroutines.runBlocking {
        val rows = com.mobile.ecosnap.core.data.collectPages { page ->
            com.mobile.ecosnap.core.model.PageResponse(page, 2, 3L, if (page == 1) listOf(1, 2) else listOf(3))
        }
        assertEquals(listOf(1, 2, 3), rows)
    }


    @Test
    fun `normalizeApiBaseUrl appends scheme and api v1 suffix consistently`() {
        assertEquals(
            "http://192.168.1.15:3000/api/v1/",
            AppConfig.normalizeApiBaseUrl("192.168.1.15:3000"),
        )
        assertEquals(
            "http://10.0.2.2:3000/api/v1/",
            AppConfig.normalizeApiBaseUrl("http://10.0.2.2:3000/api/v1"),
        )
        assertEquals(
            "https://demo.ngrok-free.app/api/v1/",
            AppConfig.normalizeApiBaseUrl("https://demo.ngrok-free.app/"),
        )
        assertTrue(AppConfig.isLocalHostUrl("http://10.0.2.2:3000/api/v1/"))
        assertTrue(AppConfig.isLocalHostUrl("http://192.168.1.15:3000"))
        assertEquals(false, AppConfig.isLocalHostUrl("https://ecosnap-api.onrender.com/api/v1/"))
    }

    @Test
    fun `validators match backend RegisterRequest and LoginRequest constraints`() {
        assertNull(Validators.validateUsernameForRegister("minh_123"))
        assertNotNull(Validators.validateUsernameForRegister("ab"))
        assertNotNull(Validators.validateUsernameForRegister("minh@123"))

        assertNull(Validators.validateEmail("minh@ecosnap.vn"))
        assertNotNull(Validators.validateEmail("invalid-email"))

        assertNull(Validators.validatePasswordForRegister("matkhau123"))
        assertNotNull(Validators.validatePasswordForRegister("12345"))

        assertNull(Validators.validateConfirmPassword("matkhau123", "matkhau123"))
        assertNotNull(Validators.validateConfirmPassword("matkhau123", "khac123"))
    }

    @Test
    fun `default Gson maps snake_case AuthResponseDto and ErrorEnvelope from Spring Boot`() {
        val gson = NetworkClient.createDefaultGson()
        val authJson = """
            {
              "token": "eyJhbGciOiJIUzI1NiJ9.abc",
              "user": {
                "id": 10,
                "username": "minh123",
                "email": "minh@ecosnap.vn",
                "full_name": "Nguyễn Văn Minh",
                "role": "user",
                "total_points": 50,
                "lifetime_points": 120
              }
            }
        """.trimIndent()

        val parsed = gson.fromJson(authJson, AuthResponseDto::class.java)
        assertEquals("eyJhbGciOiJIUzI1NiJ9.abc", parsed.token)
        assertEquals("Nguyễn Văn Minh", parsed.user.fullName)
        assertEquals(50, parsed.user.totalPoints)
        assertEquals(120, parsed.user.lifetimePoints)
        assertEquals(true, parsed.user.isCustomer)

        val errJson = """{"error":{"code":"INVALID_CREDENTIALS","message":"Sai tên đăng nhập hoặc mật khẩu"}}"""
        val err = gson.fromJson(errJson, ErrorEnvelope::class.java)
        assertEquals("INVALID_CREDENTIALS", err.error?.code)
        assertEquals("Sai tên đăng nhập hoặc mật khẩu", err.error?.message)
    }

    @Test
    fun `partner helpers map barcode lists, error codes, slugs and countdowns accurately`() {
        assertEquals(
            listOf("VXSG-SD-01", "VXSG-SD-02", "VXSG-SD-03"),
            PartnerStockFragment.parseBarcodes("vxsg-sd-01, VXSG-SD-02\nvxsg-sd-03; vxsg-sd-01"),
        )
        assertEquals("Mã đã được dùng", RedeemResultActivity.failureTitle("ALREADY_REDEEMED"))
        assertEquals("Mã đã hết hạn", RedeemResultActivity.failureTitle("QR_EXPIRED"))
        assertEquals("Sai cửa hàng", RedeemResultActivity.failureTitle("WRONG_PARTNER"))
        assertEquals("Sai Barcode cây", RedeemResultActivity.failureTitle("BARCODE_MISMATCH"))

        val slug = PlantEditActivity.slugOf("Cây Lưỡi Hổ Đẹp")
        assertTrue(slug.startsWith("cay_luoi_ho_dep_"))
        assertTrue(slug.matches(Regex("^[a-z0-9_]{2,50}$")))

        assertEquals("Quản lý tiệm", FormatUtil.roleLabel("partner", "manager"))
        assertEquals("Nhân viên tiệm", FormatUtil.roleLabel("partner", "staff"))

        // Cắt tiền tố ECOSNAP: khi quét camera QR tại quầy
        assertEquals("ECO-ABCD-1234", QrCodeGenerator.parsePayload("ECOSNAP:eco-abcd-1234"))
        assertEquals("ECO-ABCD-1234", QrCodeGenerator.parsePayload("  eco-abcd-1234 "))

        // Micro-giây (.987654) từ PostgreSQL TIMESTAMPTZ không bị cộng dồn +16 phút thành 10:07
        assertEquals("09:51, 10/12/2026", FormatUtil.dateTime("2026-12-10T09:51:38.987654"))
    }

    @Test
    fun plantLabelSheetPagingAndCode128Encoding() {
        assertEquals(1, PlantLabelPdfGenerator.pageCount(1))
        assertEquals(1, PlantLabelPdfGenerator.pageCount(PlantLabelPdfGenerator.LABELS_PER_PAGE))
        assertEquals(5, PlantLabelPdfGenerator.pageCount(100))
        // Mã server sinh phải mã hoá được Code 128 và vừa khổ nhãn (~162pt, tối thiểu ~0.6pt/vạch)
        val modules = Code128Writer().encode("ES-SENDA-K7P2QX9M")
        assertTrue(modules.size in 1..270)
    }

    @Test
    fun serverTimesPreserveOffsetsAndFractionalSeconds() {
        val local = FormatUtil.parseServerTime("2026-12-22T07:00:00.1")!!
        assertEquals(local, FormatUtil.parseServerTime("2026-12-22T00:00:00.100987Z"))
        assertEquals(local, FormatUtil.parseServerTime("2026-12-22T08:00:00.100+08:00"))
    }
}
