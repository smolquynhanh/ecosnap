package com.ecosnap.config

import com.ecosnap.health.HealthController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient

class CloudDatabaseUrlAndHealthTest {

    @Test
    fun `parseCloudPostgresUrl converts Neon and Render postgres URIs with credentials into clean JDBC config`() {
        val neon = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "postgresql://neondb_owner:Secr3t%40Pass!@ep-cool-forest.ap-southeast-1.aws.neon.tech:5432/ecosnap?sslmode=require"
        )
        assertNotNull(neon)
        assertEquals(
            "jdbc:postgresql://ep-cool-forest.ap-southeast-1.aws.neon.tech:5432/ecosnap?sslmode=require",
            neon!!.jdbcUrl,
        )
        assertEquals("neondb_owner", neon.username)
        assertEquals("Secr3t@Pass!", neon.password)

        val renderShortScheme = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "postgres://render_user:pw123@dpg-xyz.singapore-postgres.render.com/ecosnap_prod"
        )
        assertNotNull(renderShortScheme)
        assertEquals(
            "jdbc:postgresql://dpg-xyz.singapore-postgres.render.com/ecosnap_prod",
            renderShortScheme!!.jdbcUrl,
        )
        assertEquals("render_user", renderShortScheme.username)
        assertEquals("pw123", renderShortScheme.password)

        // Chuỗi JDBC chuẩn không nhúng user:pass giữ nguyên (trả về null để dùng cấu hình gốc)
        val standardJdbc = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "jdbc:postgresql://localhost:5432/ecosnap"
        )
        assertNull(standardJdbc)
    }

    @Test
    fun `parseCloudPostgresUrl normalizes Neon pooler host, psql snippet, channel_binding and sslmode`() {
        val neonPoolerSnippet = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "psql 'postgresql://neondb_owner:npg_Abc123@ep-shiny-rain-a1b2c3d4-pooler.c-2.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require'"
        )
        assertNotNull(neonPoolerSnippet)
        assertEquals(
            "jdbc:postgresql://ep-shiny-rain-a1b2c3d4.c-2.ap-southeast-1.aws.neon.tech/neondb?sslmode=require",
            neonPoolerSnippet!!.jdbcUrl,
        )
        assertEquals("neondb_owner", neonPoolerSnippet.username)
        assertEquals("npg_Abc123", neonPoolerSnippet.password)

        // Chuỗi JDBC Neon không nhúng user:pass vẫn được tự chuyển về Direct + sslmode=require
        val neonJdbcWithoutUser = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "jdbc:postgresql://ep-shiny-rain-a1b2c3d4-pooler.ap-southeast-1.aws.neon.tech/neondb"
        )
        assertNotNull(neonJdbcWithoutUser)
        assertEquals(
            "jdbc:postgresql://ep-shiny-rain-a1b2c3d4.ap-southeast-1.aws.neon.tech/neondb?sslmode=require",
            neonJdbcWithoutUser!!.jdbcUrl,
        )
        assertNull(neonJdbcWithoutUser.username)
        assertNull(neonJdbcWithoutUser.password)

        // Nếu chủ động cho phép Neon pooler thì giữ -pooler và tự gắn prepareThreshold=0 cho PgBouncer
        val neonExplicitPooler = CloudDatabaseUrlPostProcessor.parseCloudPostgresUrl(
            "postgresql://neondb_owner:npg_Abc123@ep-shiny-rain-a1b2c3d4-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require",
            allowNeonPooler = true,
        )
        assertNotNull(neonExplicitPooler)
        assertEquals(
            "jdbc:postgresql://ep-shiny-rain-a1b2c3d4-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&prepareThreshold=0",
            neonExplicitPooler!!.jdbcUrl,
        )
    }

    @Test
    fun `HealthController returns 503 when PostgreSQL query throws exception`() {
        val brokenJdbc = mock(JdbcClient::class.java)
        `when`(brokenJdbc.sql("SELECT 1")).thenThrow(RuntimeException("Connection refused"))

        @Suppress("UNCHECKED_CAST")
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<JdbcClient>
        `when`(provider.ifAvailable).thenReturn(brokenJdbc)

        val controller = HealthController(provider)
        val response = controller.health()

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.statusCode)
        assertEquals("error", response.body?.get("status"))
        assertEquals("down", response.body?.get("database"))
    }
}
