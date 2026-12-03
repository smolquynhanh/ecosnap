package com.mobile.ecosnap.data.local

import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.data.model.WasteCategory

/**
 * Dữ liệu mẫu ngoại tuyến khớp với `database/seed.sql` (8 nhóm rác + 8 điểm thu gom TP.HCM/Thủ Đức)
 * để bản đồ vẫn hoạt động đầy đủ khi chưa bật server backend cục bộ.
 */
object SampleCollectionData {

    val categories: List<WasteCategory> = listOf(
        WasteCategory(
            id = 1,
            code = "plastic",
            name = "Nhựa tái chế",
            officialGroup = "recyclable",
            isHazardous = false,
            disposalGuide = "Tráng rửa sạch, để ráo, bóp dẹp rồi bỏ vào thùng rác tái chế."
        ),
        WasteCategory(
            id = 2,
            code = "paper",
            name = "Giấy / Carton",
            officialGroup = "recyclable",
            isHazardous = false,
            disposalGuide = "Giữ khô ráo, gấp gọn và tách khỏi rác thực phẩm. Giấy ướt hoặc dính dầu mỡ thường không tái chế được."
        ),
        WasteCategory(
            id = 3,
            code = "metal",
            name = "Kim loại",
            officialGroup = "recyclable",
            isHazardous = false,
            disposalGuide = "Tráng sơ, ép dẹp lon nếu được rồi bỏ vào thùng rác tái chế."
        ),
        WasteCategory(
            id = 4,
            code = "glass",
            name = "Thủy tinh",
            officialGroup = "recyclable",
            isHazardous = false,
            disposalGuide = "Tráng sạch rồi bỏ vào thùng rác tái chế. Nếu bị vỡ, gói kỹ bằng giấy dày để tránh đứt tay."
        ),
        WasteCategory(
            id = 5,
            code = "organic",
            name = "Rác hữu cơ / thực phẩm",
            officialGroup = "food",
            isHazardous = false,
            disposalGuide = "Bỏ vào túi hoặc thùng riêng cho chất thải thực phẩm; có thể tận dụng ủ phân compost."
        ),
        WasteCategory(
            id = 6,
            code = "battery",
            name = "Pin cũ / Rác nguy hại",
            officialGroup = "other",
            isHazardous = true,
            disposalGuide = "NGUY HẠI – Không bỏ chung với rác sinh hoạt. Gom riêng và mang đến điểm thu gom pin gần nhất."
        ),
        WasteCategory(
            id = 7,
            code = "electronics",
            name = "Rác điện tử",
            officialGroup = "other",
            isHazardous = true,
            disposalGuide = "NGUY HẠI – Mang đến trung tâm bảo hành hoặc điểm thu gom e-waste."
        ),
        WasteCategory(
            id = 8,
            code = "general",
            name = "Rác sinh hoạt khác",
            officialGroup = "other",
            isHazardous = false,
            disposalGuide = "Bỏ vào thùng rác thông thường."
        )
    )

    private val categoryByCode = categories.associateBy { it.code }

    private fun cats(vararg codes: String): List<WasteCategory> =
        codes.mapNotNull { categoryByCode[it] }

    val points: List<CollectionPoint> = listOf(
        CollectionPoint(
            id = 1,
            name = "Trạm Xanh EcoSnap - Tam Bình",
            address = "638 Tô Ngọc Vân, P. Tam Bình, TP. Thủ Đức, TP.HCM",
            latitude = 10.8698,
            longitude = 106.7429,
            openHours = "T2-CN 07:00 - 20:00",
            description = "Điểm thu gom tổng hợp nhựa, giấy, kim loại và pin cũ. Vui lòng rửa sạch, ép dẹp chai nhựa và lon trước khi giao nộp.",
            phone = "028 3897 1001",
            categories = cats("plastic", "paper", "metal", "battery")
        ),
        CollectionPoint(
            id = 2,
            name = "Điểm Thu Gom Pin & Tái Chế Ngô Chí Quốc",
            address = "6/20H Đường số 10, Khu phố 3, P. Hiệp Bình, TP. Thủ Đức, TP.HCM",
            latitude = 10.8655,
            longitude = 106.7295,
            openHours = "T2-T7 07:30 - 19:30",
            description = "Có thùng riêng cho pin đã qua sử dụng và rác điện tử nhỏ. Hỗ trợ cân ký và xác nhận điểm EcoSnap tại quầy.",
            phone = "028 3897 1002",
            categories = cats("battery", "electronics", "plastic", "metal")
        ),
        CollectionPoint(
            id = 3,
            name = "Trạm Tái Chế Cộng Đồng Bình Triệu",
            address = "520/1 Quốc lộ 13, P. Hiệp Bình Phước, TP. Thủ Đức, TP.HCM",
            latitude = 10.8384,
            longitude = 106.7166,
            openHours = "T2-CN 06:30 - 21:00",
            description = "Nhận phân loại chai thủy tinh, vỏ hộp giấy, lon nhôm và nhựa sạch. Đặt cạnh cổng chính khu dân cư.",
            phone = "028 3897 1003",
            categories = cats("plastic", "paper", "metal", "glass")
        ),
        CollectionPoint(
            id = 4,
            name = "Điểm Xanh An Phú Đông",
            address = "271/7/3A An Phú Đông 3, P. An Phú Đông, Q.12, TP.HCM",
            latitude = 10.8621,
            longitude = 106.6974,
            openHours = "T2-T6 08:00 - 18:00",
            description = "Thu gom nhựa tái chế, giấy carton và kim loại gia dụng. Có khu vực tập kết riêng cho rác hữu cơ làm phân bón.",
            categories = cats("plastic", "paper", "metal", "organic")
        ),
        CollectionPoint(
            id = 5,
            name = "Nhà Văn Hóa Sinh Viên - Điểm Đổi Rác Xanh",
            address = "Lưu Hữu Phước, Đông Hòa, Dĩ An, Bình Dương (Khu ĐHQG Thủ Đức)",
            latitude = 10.8753,
            longitude = 106.8007,
            openHours = "T2-CN 07:00 - 21:00",
            description = "Trạm thu gom dành cho sinh viên và cư dân quanh Làng Đại học. Nhận pin cũ, giấy vụn, chai nhựa và vỏ lon.",
            phone = "028 3897 1005",
            categories = cats("plastic", "paper", "metal", "battery")
        ),
        CollectionPoint(
            id = 6,
            name = "Việt Nam Tái Chế - Điểm Thu Gom UBND P. Thảo Điền",
            address = "19 Thảo Điền, P. Thảo Điền, TP. Thủ Đức, TP.HCM",
            latitude = 10.8035,
            longitude = 106.7336,
            openHours = "T2-T6 08:00 - 17:00",
            description = "Chuyên thu gom pin đã qua sử dụng, rác thải nguy hại hộ gia đình và thiết bị điện tử cỡ nhỏ.",
            phone = "028 3897 1006",
            categories = cats("battery", "electronics")
        ),
        CollectionPoint(
            id = 7,
            name = "Trạm Ủ Hữu Cơ & Tái Chế Công Viên Gia Định",
            address = "Hoàng Minh Giám, P.9, Q. Phú Nhuận, TP.HCM",
            latitude = 10.8142,
            longitude = 106.6761,
            openHours = "24/7",
            description = "Thùng phân loại thông minh hoạt động 24/7 tại cổng công viên. Nhận rác hữu cơ sạch, nhựa, giấy và thủy tinh.",
            categories = cats("organic", "plastic", "paper", "glass")
        ),
        CollectionPoint(
            id = 8,
            name = "Điểm Thu Gom Xanh Công Viên Tao Đàn",
            address = "55B Nguyễn Thị Minh Khai, P. Bến Thành, Q.1, TP.HCM",
            latitude = 10.7745,
            longitude = 106.6924,
            openHours = "T2-CN 06:00 - 20:00",
            description = "Nhận tất cả nhóm rác tái chế, pin cũ và rác điện tử nhỏ. Đóng gói kỹ thủy tinh vỡ trước khi bỏ vào ngăn riêng.",
            phone = "028 3897 1008",
            categories = cats("plastic", "paper", "metal", "glass", "battery", "electronics")
        )
    )
}
