package com.ecosnap.ledger

import com.ecosnap.common.ApiException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class CustomerBalance(
    val totalPoints: Int,
    val lifetimePoints: Int,
)

@Repository
class PointLedgerRepository(
    private val jdbcClient: JdbcClient,
) {
    fun lockCustomerBalance(userId: Long): CustomerBalance? =
        jdbcClient.sql("SELECT total_points, lifetime_points FROM customers WHERE user_id = :userId FOR UPDATE")
            .param("userId", userId)
            .query { rs, _ ->
                CustomerBalance(
                    totalPoints = rs.getInt("total_points"),
                    lifetimePoints = rs.getInt("lifetime_points"),
                )
            }
            .optional()
            .orElse(null)

    fun updateCustomerBalance(userId: Long, totalPoints: Int, lifetimePoints: Int) {
        jdbcClient.sql(
            """
            UPDATE customers
            SET total_points = :totalPoints,
                lifetime_points = :lifetimePoints
            WHERE user_id = :userId
            """.trimIndent()
        )
            .param("totalPoints", totalPoints)
            .param("lifetimePoints", lifetimePoints)
            .param("userId", userId)
            .update()
    }

    fun insertTransaction(
        userId: Long,
        delta: Int,
        balanceAfter: Int,
        reason: String,
        refTable: String?,
        refId: Long?,
        note: String?,
        lifetimeDelta: Int = 0,
    ) {
        jdbcClient.sql(
            """
            INSERT INTO point_transactions (user_id, delta, lifetime_delta, balance_after, reason, ref_table, ref_id, note)
            VALUES (:userId, :delta, :lifetimeDelta, :balanceAfter, :reason, :refTable, :refId, :note)
            """.trimIndent()
        )
            .param("userId", userId)
            .param("delta", delta)
            .param("lifetimeDelta", lifetimeDelta)
            .param("balanceAfter", balanceAfter)
            .param("reason", reason)
            .param("refTable", refTable)
            .param("refId", refId)
            .param("note", note?.take(255))
            .update()
    }
}

@Service
class PointLedgerService(
    private val repository: PointLedgerRepository,
) {
    @Transactional
    fun lockBalanceOrThrow(
        userId: Long,
        forbiddenMessage: String = "Chỉ tài khoản khách hàng mới có thể thực hiện thao tác này",
    ): CustomerBalance =
        repository.lockCustomerBalance(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", forbiddenMessage)

    /**
     * Khóa dòng `customers` (`FOR UPDATE`), cập nhật `total_points` / `lifetime_points`,
     * và ghi một bản ghi bất biến kèm `balance_after` thật vào `point_transactions`.
     */
    @Transactional
    fun apply(
        userId: Long,
        delta: Int,
        reason: String,
        refTable: String? = null,
        refId: Long? = null,
        note: String? = null,
        affectLifetime: Boolean = false,
        forbiddenMessage: String = "Chỉ tài khoản khách hàng mới có thể thực hiện thao tác này",
    ): CustomerBalance {
        require(delta != 0) { "delta điểm phải khác 0" }
        require((refTable == null) == (refId == null)) { "refTable và refId phải cùng có hoặc cùng null" }

        val current = lockBalanceOrThrow(userId, forbiddenMessage)
        val newTotal = current.totalPoints + delta
        if (newTotal < 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INSUFFICIENT_POINTS", "Số dư điểm hiện tại không đủ")
        }
        val newLifetime = if (affectLifetime) {
            (current.lifetimePoints + delta).coerceAtLeast(0)
        } else {
            current.lifetimePoints
        }
        val lifetimeDelta = newLifetime - current.lifetimePoints

        repository.updateCustomerBalance(userId, newTotal, newLifetime)
        repository.insertTransaction(
            userId = userId,
            delta = delta,
            balanceAfter = newTotal,
            reason = reason,
            refTable = refTable,
            refId = refId,
            note = note,
            lifetimeDelta = lifetimeDelta,
        )

        return CustomerBalance(totalPoints = newTotal, lifetimePoints = newLifetime)
    }
}
