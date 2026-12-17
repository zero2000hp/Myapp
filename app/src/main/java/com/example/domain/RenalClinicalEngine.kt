package com.example.domain

import com.example.model.PatientProfile
import com.example.model.ReminderSchedule
import kotlin.math.roundToInt

enum class FoodSafetyLevel {
    SAFE,
    CAUTION,
    AVOID
}

data class FoodSafetyAssessment(
    val level: FoodSafetyLevel,
    val shortNote: String
)

data class CkdEvaluation(
    val stageCode: String,
    val stageTitle: String,
    val severitySummary: String,
    val proteinGramsPerDay: Int,
    val proteinPerKgLabel: String,
    val caloriesPerDay: Int,
    val recommendedWaterMl: Int,
    val sodiumMaxMg: Int,
    val potassiumMaxMg: Int,
    val phosphorusMaxMg: Int,
    val ureaStatusText: String,
    val creatinineStatusText: String,
    val keyRules: List<String>
)

data class QuickFridgePreset(
    val name: String,
    val category: String,
    val defaultQty: String
)

data class MedicalReferenceSource(
    val organization: String,
    val topic: String,
    val url: String
)

object RenalClinicalEngine {

    /**
     * Evaluates CKD stage and daily nutrition targets grounded in guidelines from
     * Vinmec, BV Đa khoa Tâm Anh, BV Thu Cúc, Nhà thuốc Long Châu, Pharmacity,
     * BV Đức Khang, and Trung tâm Y tế Quận 12.
     */
    fun evaluate(profile: PatientProfile): CkdEvaluation {
        val egfr = profile.egfr.coerceIn(1.0, 180.0)
        val weight = profile.weightKg.coerceIn(20.0, 250.0)

        val stageCode: String
        val stageTitle: String
        val severitySummary: String
        val proteinFactor: Double
        val proteinPerKgLabel: String
        val sodiumMaxMg: Int
        val potassiumMaxMg: Int
        val phosphorusMaxMg: Int

        when {
            egfr >= 90.0 -> {
                stageCode = "Độ 1"
                stageTitle = "Suy thận giai đoạn 1 (eGFR ≥ 90)"
                severitySummary = "Chức năng lọc cầu thận còn tốt. Cần ăn nhạt, giữ huyết áp ổn định và theo dõi đạm vừa phải."
                proteinFactor = 0.85
                proteinPerKgLabel = "0,8 – 0,9 g/kg/ngày"
                sodiumMaxMg = 2000
                potassiumMaxMg = 2800
                phosphorusMaxMg = 1000
            }
            egfr >= 60.0 -> {
                stageCode = "Độ 2"
                stageTitle = "Suy thận giai đoạn 2 (eGFR 60 – 89)"
                severitySummary = "Chức năng thận giảm nhẹ. Bắt đầu ăn nhạt dưới 5g muối/ngày và kiểm soát lượng đạm."
                proteinFactor = 0.80
                proteinPerKgLabel = "0,8 g/kg/ngày"
                sodiumMaxMg = 2000
                potassiumMaxMg = 2500
                phosphorusMaxMg = 900
            }
            egfr >= 45.0 -> {
                stageCode = "Độ 3a"
                stageTitle = "Suy thận giai đoạn 3a (eGFR 45 – 59)"
                severitySummary = "Suy giảm chức năng thận mức độ trung bình nhẹ. Cần hạn chế đạm vừa phải, ăn nhạt, giảm photpho và luộc rau bỏ nước đầu."
                proteinFactor = 0.75
                proteinPerKgLabel = "0,7 – 0,8 g/kg/ngày"
                sodiumMaxMg = 1800
                potassiumMaxMg = 2200
                phosphorusMaxMg = 850
            }
            egfr >= 30.0 -> {
                stageCode = "Độ 3b"
                stageTitle = "Suy thận giai đoạn 3b (eGFR 30 – 44)"
                severitySummary = "Suy giảm chức năng thận mức độ trung bình nặng. Cần giảm đạm rõ rệt, kiểm soát chặt muối, kali và photpho."
                proteinFactor = 0.65
                proteinPerKgLabel = "0,6 – 0,7 g/kg/ngày"
                sodiumMaxMg = 1500
                potassiumMaxMg = 2000
                phosphorusMaxMg = 800
            }
            egfr >= 15.0 -> {
                stageCode = "Độ 4"
                stageTitle = "Suy thận giai đoạn 4 (eGFR 15 – 29)"
                severitySummary = "Suy thận nặng. Cần tuân thủ chặt chẽ khẩu phần ít đạm, ít muối, ít kali/photpho và theo dõi lượng nước tiểu hàng ngày."
                proteinFactor = 0.60
                proteinPerKgLabel = "0,6 g/kg/ngày"
                sodiumMaxMg = 1500
                potassiumMaxMg = 1800
                phosphorusMaxMg = 800
            }
            else -> {
                stageCode = "Độ 5"
                stageTitle = "Suy thận giai đoạn 5 (eGFR < 15)"
                severitySummary = "Suy thận giai đoạn cuối. Thực đơn chỉ mang tính hỗ trợ; bắt buộc tuân theo phác đồ riêng của bác sĩ chuyên khoa Thận (có hoặc chưa lọc máu)."
                proteinFactor = 0.60
                proteinPerKgLabel = "Theo chỉ định bác sĩ (chưa lọc máu ~0,6 g/kg)"
                sodiumMaxMg = 1500
                potassiumMaxMg = 1500
                phosphorusMaxMg = 800
            }
        }

        val proteinGrams = (weight * proteinFactor).roundToInt().coerceIn(25, 85)
        val calories = (weight * 32.0).roundToInt().coerceIn(1300, 2400)

        // Vinmec & Tâm Anh fluid formula:
        // If edema/reduced urine or stage 4-5: urineOutput + 500ml (clamped 600..1500ml)
        // Otherwise: ~30ml/kg (clamped 1200..1800ml)
        val recommendedWaterMl = if (profile.edemaPresent || egfr < 30.0) {
            ((profile.urineOutputMl + 500) / 50) * 50
        } else {
            (((weight * 28.0).roundToInt()) / 50) * 50
        }.coerceIn(600, 1800)

        val ureaStatus = when {
            profile.urea <= 7.5 -> "Ure bình thường (${format1(profile.urea)} mmol/L)"
            profile.urea <= 12.0 -> "Ure tăng nhẹ (${format1(profile.urea)} mmol/L) – cần tiết chế đạm"
            else -> "Ure tăng cao (${format1(profile.urea)} mmol/L) – cần giảm đạm rõ rệt"
        }

        val creatinineStatus = when {
            profile.creatinine <= 106.0 -> "Creatinin trong ngưỡng tốt (${format0(profile.creatinine)} µmol/L)"
            profile.creatinine <= 180.0 -> "Creatinin tăng (${format0(profile.creatinine)} µmol/L) – ưu tiên đạm dễ tiêu"
            else -> "Creatinin tăng cao (${format0(profile.creatinine)} µmol/L) – theo dõi sát định lượng"
        }

        val rules = listOf(
            "Ưu tiên đạm giá trị sinh học cao (thịt heo nạc, ức gà bỏ da, cá nạc, lòng trắng trứng), chia đều vào các bữa.",
            "Nấu thật nhạt (< ${sodiumMaxMg / 1000.0}g Natri/ngày): tránh nước mắm mặn, dưa cà muối, cá khô, xúc xích, đồ hộp.",
            "Mẹo giảm Kali: gọt vỏ, cắt nhỏ rau củ và luộc bỏ nước luộc đầu, chỉ ăn phần cái.",
            "Hạn chế Photpho (< ${phosphorusMaxMg}mg/ngày): tránh nội tạng, lòng đỏ trứng quá nhiều, phô mai, nước ngọt có gas.",
            "TUYỆT ĐỐI KHÔNG ăn quả khế (chứa độc tố Caramboxin gây ngộ độc thần kinh nguy hiểm cho người suy thận)."
        )

        return CkdEvaluation(
            stageCode = stageCode,
            stageTitle = stageTitle,
            severitySummary = severitySummary,
            proteinGramsPerDay = proteinGrams,
            proteinPerKgLabel = proteinPerKgLabel,
            caloriesPerDay = calories,
            recommendedWaterMl = recommendedWaterMl,
            sodiumMaxMg = sodiumMaxMg,
            potassiumMaxMg = potassiumMaxMg,
            phosphorusMaxMg = phosphorusMaxMg,
            ureaStatusText = ureaStatus,
            creatinineStatusText = creatinineStatus,
            keyRules = rules
        )
    }

    /**
     * Checks whether an ingredient in the user's fridge is safe, needs caution, or should be avoided.
     */
    fun assessIngredientSafety(name: String, egfr: Double): FoodSafetyAssessment {
        val normalized = name.lowercase().trim()

        val strictlyAvoid = listOf(
            "khế" to "TUYỆT ĐỐI TRÁNH: Khế gây ngộ độc thần kinh cho người suy thận!",
            "dưa muối" to "Tránh: Rất nhiều muối (Natri), dễ gây tăng huyết áp và phù.",
            "cà muối" to "Tránh: Rất nhiều muối (Natri), gây hại trực tiếp cho thận.",
            "cá khô" to "Tránh: Hàm lượng muối cực cao, không phù hợp cho người suy thận.",
            "mắm tôm" to "Tránh: Quá mặn, vượt ngưỡng Natri an toàn.",
            "xúc xích" to "Tránh: Thực phẩm chế biến sẵn nhiều muối và phụ gia photpho.",
            "lạp xưởng" to "Tránh: Nhiều muối, chất bảo quản và chất béo bão hòa.",
            "thịt hộp" to "Tránh: Đồ hộp chứa rất nhiều Natri và photpho.",
            "nội tạng" to "Tránh: Gan, tim, bầu dục chứa rất nhiều Photpho và đạm xấu.",
            "gan" to "Tránh: Nội tạng giàu Photpho và purin, tạo gánh nặng cho thận.",
            "nước ngọt" to "Tránh: Nước ngọt có gas chứa nhiều photpho vô cơ gây hại thận."
        )
        for ((keyword, reason) in strictlyAvoid) {
            if (normalized.contains(keyword)) {
                return FoodSafetyAssessment(FoodSafetyLevel.AVOID, reason)
            }
        }

        val highPotassiumCaution = listOf(
            "chuối", "cam", "bơ", "khoai tây", "cà chua", "rau dền", "măng", "nấm hương", "đậu tương", "lạc", "mè"
        )
        for (keyword in highPotassiumCaution) {
            if (normalized.contains(keyword)) {
                return if (egfr < 45.0) {
                    FoodSafetyAssessment(
                        FoodSafetyLevel.CAUTION,
                        "Giàu Kali/Photpho: Với eGFR ${format0(egfr)}, chỉ dùng lượng rất ít hoặc luộc bỏ nước đầu."
                    )
                } else {
                    FoodSafetyAssessment(
                        FoodSafetyLevel.CAUTION,
                        "Lưu ý Kali vừa phải: Nên dùng lượng nhỏ và luộc bỏ nước đầu nếu là rau củ."
                    )
                }
            }
        }

        return FoodSafetyAssessment(
            FoodSafetyLevel.SAFE,
            "Phù hợp chế độ ăn suy thận khi cân đúng định lượng và nấu nhạt."
        )
    }

    val quickFridgePresets: List<QuickFridgePreset> = listOf(
        QuickFridgePreset("Thịt heo nạc thăn", "protein", "300g"),
        QuickFridgePreset("Ức gà bỏ da", "protein", "300g"),
        QuickFridgePreset("Cá lóc phi lê", "protein", "300g"),
        QuickFridgePreset("Cá trắm / cá rô phi", "protein", "300g"),
        QuickFridgePreset("Tôm tươi", "protein", "250g"),
        QuickFridgePreset("Trứng gà (lòng trắng)", "protein", "6 quả"),
        QuickFridgePreset("Đậu phụ trắng", "protein", "2 bìa"),
        QuickFridgePreset("Bí đao", "vegetable", "1 quả"),
        QuickFridgePreset("Bầu xanh", "vegetable", "1 quả"),
        QuickFridgePreset("Bắp cải trắng", "vegetable", "1/2 cái"),
        QuickFridgePreset("Cải ngọt / cải thảo", "vegetable", "1 bó"),
        QuickFridgePreset("Su hào", "vegetable", "2 củ"),
        QuickFridgePreset("Cà rốt", "vegetable", "2 củ"),
        QuickFridgePreset("Dưa chuột", "vegetable", "3 quả"),
        QuickFridgePreset("Giá đỗ", "vegetable", "200g"),
        QuickFridgePreset("Gạo tẻ", "carb", "1 kg"),
        QuickFridgePreset("Miến dong", "carb", "300g"),
        QuickFridgePreset("Bún tươi / bánh phở", "carb", "400g"),
        QuickFridgePreset("Táo ta / táo tây", "fruit", "4 quả"),
        QuickFridgePreset("Lê ngọt", "fruit", "3 quả"),
        QuickFridgePreset("Thanh long trắng", "fruit", "2 quả")
    )

    fun defaultRemindersForTarget(userId: String, waterTargetMl: Int): List<ReminderSchedule> {
        val safeTarget = waterTargetMl.coerceIn(600, 2500)
        // Distribute daily water evenly across 6 comfortable drinking times
        val slotCount = 6
        val baseCup = ((safeTarget / slotCount) / 25) * 25
        val cupMl = baseCup.coerceIn(100, 350)
        val remainder = (safeTarget - cupMl * slotCount).coerceAtLeast(0)

        val waterTimes = listOf(
            Triple("water_1", "Uống nước buổi sáng sớm", Pair(7, 0)),
            Triple("water_2", "Uống nước giữa buổi sáng", Pair(9, 30)),
            Triple("water_3", "Uống nước trước bữa trưa", Pair(11, 15)),
            Triple("water_4", "Uống nước đầu giờ chiều", Pair(14, 0)),
            Triple("water_5", "Uống nước giữa buổi chiều", Pair(16, 30)),
            Triple("water_6", "Uống nước buổi tối sớm", Pair(19, 30))
        )

        val meals = listOf(
            ReminderSchedule(
                id = "meal_breakfast",
                userId = userId,
                title = "Bữa Sáng",
                reminderType = "meal",
                hour = 7,
                minute = 15,
                amountMl = 0,
                enabled = true,
                sortOrder = 1
            ),
            ReminderSchedule(
                id = "meal_lunch",
                userId = userId,
                title = "Bữa Trưa",
                reminderType = "meal",
                hour = 11,
                minute = 30,
                amountMl = 0,
                enabled = true,
                sortOrder = 2
            ),
            ReminderSchedule(
                id = "meal_snack",
                userId = userId,
                title = "Bữa Phụ Chiều",
                reminderType = "meal",
                hour = 15,
                minute = 0,
                amountMl = 0,
                enabled = true,
                sortOrder = 3
            ),
            ReminderSchedule(
                id = "meal_dinner",
                userId = userId,
                title = "Bữa Tối",
                reminderType = "meal",
                hour = 18,
                minute = 0,
                amountMl = 0,
                enabled = true,
                sortOrder = 4
            )
        )

        val waters = waterTimes.mapIndexed { idx, (id, title, time) ->
            val extra = if (idx == 1) (remainder / 25) * 25 else 0
            ReminderSchedule(
                id = id,
                userId = userId,
                title = title,
                reminderType = "water",
                hour = time.first,
                minute = time.second,
                amountMl = (cupMl + extra).coerceIn(50, 500),
                enabled = true,
                sortOrder = 10 + idx
            )
        }

        return meals + waters
    }

    val medicalReferenceSources: List<MedicalReferenceSource> = listOf(
        MedicalReferenceSource(
            organization = "Hệ thống Y tế Vinmec",
            topic = "Các chỉ số đánh giá chức năng thận (Ure, Creatinin, eGFR) & Chế độ ăn suy thận mạn không lọc máu",
            url = "vinmec.com"
        ),
        MedicalReferenceSource(
            organization = "Bệnh viện Đa khoa Tâm Anh",
            topic = "Thực đơn và định lượng dinh dưỡng cho người suy thận độ 3",
            url = "tamanhhospital.vn"
        ),
        MedicalReferenceSource(
            organization = "Hệ thống Y tế Thu Cúc TCI",
            topic = "Thực đơn 7 ngày cho người suy thận độ 3 & mẹo sơ chế giảm Kali",
            url = "benhvienthucuc.vn"
        ),
        MedicalReferenceSource(
            organization = "Nhà thuốc Long Châu & Pharmacity",
            topic = "Cách xây dựng thực đơn hàng ngày và lựa chọn thực phẩm an toàn",
            url = "nhathuoclongchau.com.vn • pharmacity.vn"
        ),
        MedicalReferenceSource(
            organization = "Bệnh viện Đức Khang & TTYT Quận 12",
            topic = "Chế độ ăn uống cho người suy thận độ 1, 2, 3 và dấu hiệu từng giai đoạn",
            url = "bvduckhang.com • medinet.gov.vn"
        )
    )

    fun formatLiters(ml: Int): String {
        val liters = ml / 1000.0
        return String.format(java.util.Locale.US, "%.2f lít", liters)
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(java.util.Locale.US, "%02d:%02d", hour, minute)

    private fun format1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
    private fun format0(v: Double): String = String.format(java.util.Locale.US, "%.0f", v)
}
