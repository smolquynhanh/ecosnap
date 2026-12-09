package com.ecosnap.config

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component

/**
 * Khởi tạo dữ liệu demo lúc khởi động (PostgreSQL) — chỉ chạy khi
 * `app.demo-bootstrap = true` (`DEMO_BOOTSTRAP=true`, dành cho máy dev):
 *  - Tạo danh mục lõi, trạm đối tác mẫu, cây + kho barcode, 4 tài khoản Demo
 *    điền nhanh trên màn Đăng nhập và đặt mật khẩu cho tài khoản seed còn hash giữ chỗ.
 *  - Tuyệt đối không bật trên môi trường production.
 *  - Idempotent: chỉ THÊM khi chưa có (`ON CONFLICT DO NOTHING`), không ghi đè chỉnh sửa của Admin.
 */
@Component
@Order(1)
class PlaceholderPasswordMigrator(
    private val jdbcClient: JdbcClient,
    private val passwordEncoder: PasswordEncoder,
    private val properties: AppProperties,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (!properties.demoBootstrap) {
            log.info("EcoSnap demo bootstrap is disabled (set DEMO_BOOTSTRAP=true on a dev machine to create demo data)")
            return
        }
        log.warn("EcoSnap demo bootstrap is ENABLED: demo accounts with hard-coded passwords will be created. Never enable this in production.")
        runCatching {
            seedCoreCatalogAndDemoData()
            migratePlaceholderPasswords()
        }.onFailure { ex ->
            log.warn("EcoSnap demo bootstrap warning: {}", ex.message)
        }
    }

    private fun seedCoreCatalogAndDemoData() {
        // 1. Đảm bảo 8 nhóm rác có đủ điểm thưởng & mã màu hiển thị
        val categories = listOf(
            arrayOf<Any>("plastic", "Nhựa tái chế", "recyclable", false, 10, "#1E88E5", "1. Đổ sạch nước, tráng sơ chai/hộp.\n2. Bóp dẹp để tiết kiệm chỗ.\n3. Bỏ vào thùng tái chế hoặc mang đến điểm thu gom nhựa."),
            arrayOf<Any>("paper", "Giấy/Carton", "recyclable", false, 8, "#8D6E63", "1. Giữ giấy khô, không dính dầu mỡ.\n2. Gấp phẳng thùng carton, gỡ băng keo.\n3. Hộp sữa giấy: tráng sạch, ép dẹp."),
            arrayOf<Any>("metal", "Kim loại", "recyclable", false, 12, "#607D8B", "1. Tráng sạch lon, hộp kim loại.\n2. Bóp dẹp lon nhôm.\n3. Mang đến điểm thu mua phế liệu/tái chế."),
            arrayOf<Any>("glass", "Thủy tinh", "recyclable", false, 10, "#00897B", "1. Tháo nắp, tráng sạch chai lọ.\n2. Không bỏ chung kính vỡ, gương, bóng đèn.\n3. Đặt nhẹ vào thùng thủy tinh."),
            arrayOf<Any>("organic", "Rác hữu cơ", "food", false, 5, "#43A047", "1. Tách riêng thức ăn thừa, vỏ trái cây.\n2. Để ráo nước, không lẫn túi nilon.\n3. Có thể ủ compost để bón cây."),
            arrayOf<Any>("battery", "Rác nguy hại/Pin", "other", true, 20, "#E53935", "1. KHÔNG bỏ chung rác sinh hoạt.\n2. Dán băng keo hai cực pin, cho vào hộp kín.\n3. Mang đến điểm thu gom pin/rác nguy hại."),
            arrayOf<Any>("electronics", "Rác điện tử", "other", true, 15, "#FB8C00", "1. Không tháo rời pin phồng.\n2. Mang đến trung tâm bảo hành hoặc điểm thu gom e-waste."),
            arrayOf<Any>("general", "Rác sinh hoạt khác", "other", false, 5, "#757575", "1. Buộc gọn trong túi rác sinh hoạt.\n2. Tách riêng phần tái chế trước khi bỏ."),
        )
        for (c in categories) {
            jdbcClient.sql(
                """
                INSERT INTO waste_categories (code, name, official_group, is_hazardous, reward_points, color_hex, disposal_guide)
                VALUES (:code, :name, :grp, :haz, :pts, :color, :guide)
                ON CONFLICT (code) DO NOTHING
                """.trimIndent()
            )
                .param("code", c[0])
                .param("name", c[1])
                .param("grp", c[2])
                .param("haz", c[3])
                .param("pts", c[4])
                .param("color", c[5])
                .param("guide", c[6])
                .update()
        }

        // 2. Đảm bảo có ít nhất 1 model AI mặc định (chỉ chèn active nếu chưa có model nào active)
        val hasActiveModel = jdbcClient.sql("SELECT COUNT(*) FROM model_versions WHERE is_active = TRUE")
            .query(Long::class.java).single() > 0
        jdbcClient.sql(
            """
            INSERT INTO model_versions (version, architecture, runtime, notes, is_active)
            VALUES ('mobilenetv3_v1.0.0', 'MobileNetV3', 'MediaPipe', 'Default on-device waste classifier', :active)
            ON CONFLICT (version) DO NOTHING
            """.trimIndent()
        ).param("active", !hasActiveModel).update()

        // 3. Đảm bảo từ điển vật phẩm tra cứu nhanh
        val lookupSamples = listOf(
            arrayOf("plastic", "Chai nước suối PET", "chai nhua pet lavie aquafina nuoc ngot", "Tháo nắp, bóp dẹp trước khi bỏ thùng tái chế."),
            arrayOf("paper", "Vỏ hộp sữa giấy (Tetra Pak)", "hop sua giay vinamilk milo th true milk", "Cắt góc, tráng sạch sữa thừa, ép phẳng."),
            arrayOf("paper", "Thùng giấy Carton", "thung giay bia carton shopee tiki", "Gỡ băng keo nhựa và gấp phẳng."),
            arrayOf("metal", "Vỏ lon nước ngọt / bia", "lon nhom coca pepsi bia", "Đổ hết nước, ép dẹp dọc thân lon."),
            arrayOf("glass", "Chai lọ thủy tinh", "chai lo thuy tinh hu yen nuoc tuong", "Tráng sạch; nếu vỡ phải bọc kỹ bằng giấy dày."),
            arrayOf("organic", "Vỏ trái cây & rau củ", "vo chuoi cam rau cu thuc an thua ba ca phe", "Để ráo nước, rất tốt để ủ phân compost."),
            arrayOf("battery", "Pin tiểu AA / AAA đã dùng", "pin aa aaa pin con tho pin remote", "Dán băng keo 2 đầu cực pin, đem tới điểm thu gom pin."),
            arrayOf("electronics", "Sạc cáp & tai nghe hỏng", "day sac tai nghe dien thoai cu chuột bàn phím", "Giao tại điểm thu gom rác điện tử (e-waste)."),
            arrayOf("general", "Túi nilon bẩn / hộp xốp dính mỡ", "tui nilon ban hop xop giay an", "Dính dầu mỡ không tái chế được – bỏ thùng rác sinh hoạt."),
        )
        for (item in lookupSamples) {
            jdbcClient.sql(
                """
                INSERT INTO items (category_id, name, keywords, note)
                SELECT id, :name, :kw, :note FROM waste_categories WHERE code = :cat
                ON CONFLICT (name) DO NOTHING
                """.trimIndent()
            )
                .param("cat", item[0])
                .param("name", item[1])
                .param("kw", item[2])
                .param("note", item[3])
                .update()
        }

        // 4. Đảm bảo Trạm đối tác chính "Vườn Xanh Sài Gòn" & kho 8 loại cây minh họa + Barcode chậu cây
        jdbcClient.sql(
            """
            INSERT INTO partners (code, name, address, phone, latitude, longitude, opens_at, closes_at, open_days, is_active)
            VALUES (
              'VUON_XANH_SG', 'Vườn Xanh Sài Gòn',
              '18 Đường số 7, Phường An Phú, TP. Thủ Đức, TP.HCM',
              '028 3899 2026', 10.7992, 106.7445,
              TIME '08:00:00', TIME '20:00:00', '1,2,3,4,5,6,7', TRUE
            )
            ON CONFLICT (code) DO NOTHING
            """.trimIndent()
        ).update()

        val vuonXanhId = jdbcClient.sql("SELECT id FROM partners WHERE code = 'VUON_XANH_SG'")
            .query(Long::class.java).single()

        val plants = listOf(
            arrayOf<Any>("sen_da_nau", "Sen đá", "Chậu sen đá lá dày xếp đài hoa nhỏ gọn cao 8–12 cm.", "Trang trí bàn học xanh mát, tạo cảm hứng tích cực mỗi ngày.", "Tưới 1–2 lần/tuần vào gốc khi đất khô; ưa sáng nhẹ.", "/static/plants/sen_da.png", 60),
            arrayOf<Any>("xuong_rong_tai_tho", "Xương rồng mini", "Thân xanh khỏe khoắn, chịu hạn cực tốt, chậu gốm nung.", "Điểm nhấn sinh động cho bệ cửa sổ nhiều nắng.", "Tưới ít nước mỗi 7–10 ngày; tránh đọng nước trên đỉnh thân.", "/static/plants/xuong_rong.png", 80),
            arrayOf<Any>("trau_ba_de_vuong", "Trầu bà", "Lá hình tim xanh bóng mềm mại, phát triển nhanh trong nhà.", "Hấp thụ khí độc nhẹ và giảm mỏi mắt khi làm việc lâu.", "Tưới ẩm 2 lần/tuần, lau lá định kỳ.", "/static/plants/trau_ba.png", 120),
            arrayOf<Any>("luoi_ho_mini", "Lưỡi hổ", "Lá dài thẳng đứng, viền vàng. Cao 30–40 cm.", "Lọc không khí, nhả oxy ban đêm – hợp đặt phòng ngủ.", "Tưới 1–2 tuần/lần, chịu bóng râm.", "/static/plants/luoi_ho.png", 150),
            arrayOf<Any>("lan_y_mini", "Lan ý (Peace lily)", "Lá xanh thẫm bóng mượt kèm hoa mo trắng thanh lịch.", "Cân bằng độ ẩm phòng máy lạnh và lọc benzen/formaldehyde.", "Giữ đất ẩm mát, tưới 2–3 lần/tuần.", "/static/plants/lan_y.png", 180),
            arrayOf<Any>("kim_ngan_de_ban", "Kim tiền", "Lá kép xanh mướt mọc đối xứng khỏe khoắn.", "Biểu tượng thịnh vượng, sức sống bền bỉ nơi công sở.", "Tưới 1 lần/tuần, đặt nơi ánh sáng tán xạ.", "/static/plants/kim_tien.png", 200),
            arrayOf<Any>("phat_tai_bup_sen", "Phát tài", "Thân đốt xanh tươi, tán lá xòe tròn cân đối.", "Mang lại sinh khí tươi mới, rất dễ sống.", "Tưới 2 lần/tuần, tránh nắng gắt trực tiếp.", "/static/plants/phat_tai.png", 250),
            arrayOf<Any>("cau_tieu_tram", "Cau tiểu trâm", "Bụi lá mảnh xanh non giống rặng dừa mini.", "Lọc bụi mịn và làm dịu không gian bàn máy tính.", "Phun sương 2–3 lần/tuần, ưa mát.", "/static/plants/cau_tieu_tram.png", 300),
        )
        for (p in plants) {
            jdbcClient.sql(
                """
                INSERT INTO plants (code, name, description, benefits, care_guide, image_url, points_required, is_active)
                VALUES (:code, :name, :desc, :ben, :care, :img, :pts, TRUE)
                ON CONFLICT (code) DO NOTHING
                """.trimIndent()
            )
                .param("code", p[0])
                .param("name", p[1])
                .param("desc", p[2])
                .param("ben", p[3])
                .param("care", p[4])
                .param("img", p[5])
                .param("pts", p[6])
                .update()

            val plantId = jdbcClient.sql("SELECT id FROM plants WHERE code = :code")
                .param("code", p[0]).query(Long::class.java).single()
            val shortTag = (p[0] as String).take(5).uppercase()
            for (idx in 1..6) {
                val bc = String.format("VXSG-%s-%03d", shortTag, idx)
                jdbcClient.sql(
                    """
                    INSERT INTO plant_items (plant_id, partner_id, barcode, status)
                    VALUES (:pl, :pt, :bc, 'available')
                    ON CONFLICT (barcode) DO NOTHING
                    """.trimIndent()
                )
                    .param("pl", plantId)
                    .param("pt", vuonXanhId)
                    .param("bc", bc)
                    .update()
            }
        }

        // 5. Đảm bảo 4 Tài khoản Demo điền nhanh trên màn Đăng nhập
        val adminDemoId = ensureDemoUser(
            username = "eco_admin",
            email = "admin@ecosnap.local",
            rawPass = "EcoAdmin@2026",
            fullName = "Quản trị EcoSnap",
            role = "admin",
        )
        jdbcClient.sql(
            "INSERT INTO admins (user_id, admin_level) VALUES (:id, 'super_admin') ON CONFLICT (user_id) DO NOTHING"
        ).param("id", adminDemoId).update()

        val managerDemoId = ensureDemoUser(
            username = "vuonxanh_mgr",
            email = "shop@ecosnap.local",
            rawPass = "EcoShop@2026",
            fullName = "Quản lý Vườn Xanh SG",
            role = "partner",
        )
        jdbcClient.sql(
            """
            INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role)
            VALUES (:uid, :pid, 'VX-MGR-01', 'manager')
            ON CONFLICT (user_id) DO UPDATE SET partner_id = EXCLUDED.partner_id, staff_role = 'manager'
            """.trimIndent()
        ).param("uid", managerDemoId).param("pid", vuonXanhId).update()

        val staffDemoId = ensureDemoUser(
            username = "vuonxanh_staff",
            email = "staff@ecosnap.local",
            rawPass = "EcoStaff@2026",
            fullName = "Nhân viên Quầy Vườn Xanh",
            role = "partner",
        )
        jdbcClient.sql(
            """
            INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role)
            VALUES (:uid, :pid, 'VX-STF-01', 'staff')
            ON CONFLICT (user_id) DO UPDATE SET partner_id = EXCLUDED.partner_id, staff_role = 'staff'
            """.trimIndent()
        ).param("uid", staffDemoId).param("pid", vuonXanhId).update()

        val userDemoId = ensureDemoUser(
            username = "minhanh_eco",
            email = "user@ecosnap.local",
            rawPass = "EcoUser@2026",
            fullName = "Nguyễn Minh Anh",
            role = "user",
        )
        ensureDemoCustomerWithSampleHistory(userDemoId)
        ensureCommunityLeaderboardUsers()
        ensureSampleCollectionPoints(adminDemoId, userDemoId)
    }

    private fun ensureDemoUser(
        username: String,
        email: String,
        rawPass: String,
        fullName: String,
        role: String,
    ): Long {
        val existing = jdbcClient.sql("SELECT id FROM users WHERE LOWER(email) = LOWER(:email) LIMIT 1")
            .param("email", email)
            .query(Long::class.java)
            .optional()
            .orElse(null)
        if (existing != null) return existing

        return jdbcClient.sql(
            """
            INSERT INTO users (username, email, password_hash, full_name, role, is_confirmed, is_active)
            VALUES (:u, :e, :p, :n, :r, TRUE, TRUE)
            RETURNING id
            """.trimIndent()
        )
            .param("u", username)
            .param("e", email)
            .param("p", passwordEncoder.encode(rawPass))
            .param("n", fullName)
            .param("r", role)
            .query(Long::class.java)
            .single()
    }

    private fun ensureDemoCustomerWithSampleHistory(userId: Long) {
        val exists = jdbcClient.sql("SELECT COUNT(*) FROM customers WHERE user_id = :id")
            .param("id", userId).query(Long::class.java).single() > 0
        if (exists) return

        jdbcClient.sql("INSERT INTO customers (user_id, total_points, lifetime_points) VALUES (:id, 312, 312)")
            .param("id", userId).update()
        jdbcClient.sql(
            """
            INSERT INTO point_transactions (user_id, delta, lifetime_delta, balance_after, reason, note)
            VALUES (:id, 312, 312, 312, 'admin_adjust', 'Điểm khởi tạo tài khoản demo')
            """.trimIndent()
        ).param("id", userId).update()

        // Tạo vài lượt quét mẫu trong 6 ngày gần đây để biểu đồ Tuần/Tháng hiển thị trực quan ngay lần đầu mở
        val samples = listOf(
            Triple("plastic", 10, 5),
            Triple("paper", 8, 4),
            Triple("metal", 12, 3),
            Triple("battery", 20, 2),
            Triple("glass", 10, 1),
            Triple("organic", 5, 0),
        )
        for ((catCode, pts, daysAgo) in samples) {
            jdbcClient.sql(
                """
                INSERT INTO scans (user_id, category_id, predicted_category_id, confidence, points_earned, created_at)
                SELECT :uid, id, id, 0.89, :pts, NOW() - MAKE_INTERVAL(days => :days)
                FROM waste_categories WHERE code = :code
                """.trimIndent()
            )
                .param("uid", userId)
                .param("pts", pts)
                .param("days", daysAgo)
                .param("code", catCode)
                .update()
        }
    }

    private fun ensureCommunityLeaderboardUsers() {
        val peers = listOf(
            Triple("le_thu_ha", "demo1@ecosnap.local", "Lê Thu Hà" to 260),
            Triple("bui_duc_thinh", "demo2@ecosnap.local", "Bùi Đức Thịnh" to 210),
            Triple("tran_gia_bao", "demo3@ecosnap.local", "Trần Gia Bảo" to 180),
            Triple("hoang_mai_chi", "demo4@ecosnap.local", "Hoàng Mai Chi" to 140),
        )
        for ((uname, mail, pair) in peers) {
            val uid = ensureDemoUser(uname, mail, "EcoUser@2026", pair.first, "user")
            val hasCust = jdbcClient.sql("SELECT COUNT(*) FROM customers WHERE user_id = :id")
                .param("id", uid).query(Long::class.java).single() > 0
            if (!hasCust) {
                jdbcClient.sql("INSERT INTO customers (user_id, total_points, lifetime_points) VALUES (:id, :p, :p)")
                    .param("id", uid).param("p", pair.second).update()
                jdbcClient.sql(
                    """
                    INSERT INTO point_transactions (user_id, delta, lifetime_delta, balance_after, reason, note)
                    VALUES (:id, :p, :p, :p, 'admin_adjust', 'Điểm khởi tạo tài khoản demo')
                    """.trimIndent()
                ).param("id", uid).param("p", pair.second).update()
            }
        }
    }

    private fun ensureSampleCollectionPoints(adminId: Long, proposerUserId: Long) {
        val count = jdbcClient.sql("SELECT COUNT(*) FROM collection_points").query(Long::class.java).single()
        if (count == 0L) {
            val approvedPoints = listOf(
                arrayOf<Any>("Trạm Tái Chế Xanh Bến Thành", "45 Lê Lợi, P. Bến Thành, Quận 1, TP.HCM", 10.7731, 106.6983),
                arrayOf<Any>("Điểm Thu Gom Pin & Tái Chế Thủ Đức", "638 Tô Ngọc Vân, P. Tam Bình, TP. Thủ Đức", 10.8698, 106.7429),
                arrayOf<Any>("Nhà Văn Hóa Sinh Viên ĐHQG", "Lưu Hữu Phước, Đông Hòa, Dĩ An (Làng Đại Học)", 10.8753, 106.8007),
                arrayOf<Any>("Trạm Xanh Công Viên Gia Định", "Hoàng Minh Giám, P.9, Q. Phú Nhuận, TP.HCM", 10.8142, 106.6761),
            )
            for (pt in approvedPoints) {
                val pid = jdbcClient.sql(
                    """
                    INSERT INTO collection_points
                      (name, address, latitude, longitude, opens_at, closes_at, open_days, status, approved_by)
                    VALUES (
                      :name, :addr, :lat, :lng,
                      TIME '07:00:00', TIME '19:00:00', '1,2,3,4,5,6,7', 'approved', :adm
                    )
                    RETURNING id
                    """.trimIndent()
                )
                    .param("name", pt[0])
                    .param("addr", pt[1])
                    .param("lat", pt[2])
                    .param("lng", pt[3])
                    .param("adm", adminId)
                    .query(Long::class.java)
                    .single()
                jdbcClient.sql(
                    """
                    INSERT INTO point_categories (point_id, category_id)
                    SELECT :pid, id FROM waste_categories WHERE code IN ('plastic','paper','metal','battery')
                    ON CONFLICT (point_id, category_id) DO NOTHING
                    """.trimIndent()
                ).param("pid", pid).update()
            }
        }

        val pendingCount = jdbcClient.sql("SELECT COUNT(*) FROM collection_points WHERE status = 'pending'")
            .query(Long::class.java).single()
        if (pendingCount == 0L) {
            val pid = jdbcClient.sql(
                """
                INSERT INTO collection_points
                  (name, address, latitude, longitude, opens_at, closes_at, open_days, description, status, suggested_by)
                VALUES (
                  'Điểm Thu Gom Pin Thư Viện Trung Tâm ĐHQG',
                  'Khu phố 6, P. Linh Trung, TP. Thủ Đức, TP.HCM',
                  10.8702, 106.8031,
                  TIME '08:00:00', TIME '17:30:00', '1,2,3,4,5,6',
                  'Thùng thu gom pin cũ và vỏ chai nhựa ngay sảnh thư viện.',
                  'pending', :uid
                )
                RETURNING id
                """.trimIndent()
            ).param("uid", proposerUserId).query(Long::class.java).single()
            jdbcClient.sql(
                """
                INSERT INTO point_categories (point_id, category_id)
                SELECT :pid, id FROM waste_categories WHERE code IN ('battery','plastic','paper')
                ON CONFLICT (point_id, category_id) DO NOTHING
                """.trimIndent()
            ).param("pid", pid).update()
        }
    }

    private fun migratePlaceholderPasswords() {
        val count = jdbcClient.sql(
            "SELECT COUNT(*) FROM users WHERE password_hash LIKE '${'$'}2b${'$'}10${'$'}placeholder_replace_before_deploy%'"
        ).query(Long::class.java).single()

        if (count > 0) {
            val realHash = passwordEncoder.encode("EcoSnap@123")
            val updated = jdbcClient.sql(
                """
                UPDATE users
                SET password_hash = :hash
                WHERE password_hash LIKE '${'$'}2b${'$'}10${'$'}placeholder_replace_before_deploy%'
                """.trimIndent()
            ).param("hash", realHash).update()
            log.info("EcoSnap Dev Bootstrap: Initialized default password (EcoSnap@123) for {} seeded accounts", updated)
        }
    }
}
