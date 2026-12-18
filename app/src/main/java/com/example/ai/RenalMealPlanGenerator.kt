package com.example.ai

import android.util.Log
import com.example.domain.CkdEvaluation
import com.example.model.CookingStep
import com.example.model.DayMealPlan
import com.example.model.FridgeItem
import com.example.model.MealEntry
import com.example.model.PatientProfile
import com.example.model.WeeklyMealPlan
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val TAG = "RenalMealPlanAI"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class RenalMealPlanGenerator {

    private val stepSchema = Schema.obj(
        properties = mapOf(
            "stepIndex" to Schema.integer(description = "Số thứ tự bước bắt đầu từ 1"),
            "instruction" to Schema.string(description = "Hướng dẫn ngắn gọn, rõ ràng, dễ hiểu cho người bận rộn và lớn tuổi"),
            "durationMinutes" to Schema.integer(description = "Thời gian thực hiện bước này tính bằng phút (1-20)"),
            "actionType" to Schema.string(description = "Loại thao tác chính của bước này, CHỈ chọn 1 trong 5 giá trị: wash (rửa/ngâm rau củ), chop (thái/cắt/sơ chế/ướp), steam (hấp/chưng cách thủy), boil (luộc/chần/nấu canh/nấu cháo), stirfry (xào nhanh/áp chảo/trộn/bày món)")
        )
    )

    private val mealSchema = Schema.obj(
        properties = mapOf(
            "mealType" to Schema.string(description = "Bữa Sáng, Bữa Trưa, Bữa Phụ, hoặc Bữa Tối"),
            "mealTimeLabel" to Schema.string(description = "Giờ ăn gợi ý dạng HH:mm ví dụ 07:15"),
            "dishName" to Schema.string(description = "Tên các món ăn trong bữa, nhanh gọn không cầu kỳ"),
            "portionSummary" to Schema.string(description = "Định lượng cụ thể bằng gram hoặc ml cho từng món"),
            "cookMinutes" to Schema.integer(description = "Tổng thời gian chế biến tính bằng phút (2-20)"),
            "kidneyNote" to Schema.string(description = "Lưu ý dinh dưỡng thận ngắn gọn cho bữa này (ví dụ bỏ nước luộc rau, nêm nhạt)"),
            "ingredients" to Schema.array(
                items = Schema.string(),
                description = "Danh sách nguyên liệu kèm định lượng chính xác (ví dụ: Cá lóc 70g, Bí đao 100g)"
            ),
            "steps" to Schema.array(
                items = stepSchema,
                description = "2 đến 3 bước chế biến tuần tự có thời gian từng bước"
            )
        )
    )

    private val daySchema = Schema.obj(
        properties = mapOf(
            "dayIndex" to Schema.integer(description = "Chỉ số ngày từ 0 (Thứ Hai) đến 6 (Chủ Nhật)"),
            "dayName" to Schema.string(description = "Tên thứ bằng tiếng Việt: Thứ Hai, Thứ Ba, Thứ Tư, Thứ Năm, Thứ Sáu, Thứ Bảy, Chủ Nhật"),
            "totalProteinG" to Schema.integer(description = "Tổng lượng đạm ước tính cả ngày tính bằng gram"),
            "totalCalories" to Schema.integer(description = "Tổng năng lượng ước tính cả ngày tính bằng kcal"),
            "meals" to Schema.array(
                items = mealSchema,
                description = "4 bữa trong ngày: Bữa Sáng, Bữa Trưa, Bữa Phụ, Bữa Tối"
            )
        )
    )

    private val weeklyPlanSchema = Schema.obj(
        properties = mapOf(
            "nutritionNote" to Schema.string(description = "Lời dặn dinh dưỡng tổng quan cho cả tuần dựa trên chỉ số Ure, Creatinin, eGFR và nguyên liệu tủ lạnh"),
            "days" to Schema.array(
                items = daySchema,
                description = "Danh sách đầy đủ 7 ngày từ Thứ Hai đến Chủ Nhật"
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            Bạn là chuyên gia dinh dưỡng lâm sàng bệnh thận tại Việt Nam, xây dựng thực đơn theo hướng dẫn y khoa từ Vinmec, Bệnh viện Đa khoa Tâm Anh, Bệnh viện Thu Cúc, Nhà thuốc Long Châu, Pharmacity và Bệnh viện Đức Khang.
            Quy tắc bắt buộc:
            1. Luôn thiết kế thực đơn ĐỦ 7 NGÀY (Thứ Hai đến Chủ Nhật), mỗi ngày ĐÚNG 4 BỮA: Bữa Sáng (07:15), Bữa Trưa (11:30), Bữa Phụ (15:00), Bữa Tối (18:00).
            2. CHỈ sử dụng các thực phẩm có sẵn trong tủ lạnh do người dùng cung cấp (có thể bổ sung gia vị cơ bản như cơm tẻ, dầu ăn thực vật, gừng, hành lá, lượng rất nhỏ muối/nước mắm nhạt). Nếu tủ lạnh có thực phẩm nguy hiểm cho thận (khế, dưa muối, cá khô, đồ hộp, nội tạng, xúc xích), TUYỆT ĐỐI KHÔNG đưa vào thực đơn và ghi rõ cảnh báo trong nutritionNote.
            3. CHỈ chọn các món chế biến NHANH GỌN, KHÔNG CẦU KỲ (ưu tiên luộc, hấp, áp chảo nhanh, canh nấu đơn giản; tổng thời gian nấu mỗi bữa chính 10–20 phút, bữa phụ 2–5 phút) cho gia đình đi làm ít thời gian nấu nướng.
            4. Ghi ĐỊNH LƯỢNG CỤ THỂ bằng gram/ml cho từng món và từng nguyên liệu phù hợp đúng cân nặng và mức đạm/ngày theo độ suy thận.
            5. Mỗi món có 2–3 bước chế biến rất rõ ràng, ngắn gọn, có số phút cụ thể cho từng bước. Với rau củ cần luộc, luôn nhắc mẹo luộc sôi và bỏ nước luộc đầu để giảm Kali.
            6. Ngôn ngữ tiếng Việt chuẩn xác, câu ngắn gọn, dễ đọc cho người lớn tuổi.
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = weeklyPlanSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW (never MINIMAL)
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun generateWeeklyPlan(
        userId: String,
        profile: PatientProfile,
        evaluation: CkdEvaluation,
        fridgeItems: List<FridgeItem>
    ): WeeklyMealPlan {
        val fridgeListText = fridgeItems.joinToString(", ") { item ->
            if (item.quantityText.isNotBlank()) "${item.name} (${item.quantityText})" else item.name
        }

        val prompt = """
            Hãy thiết kế thực đơn 7 ngày (Thứ Hai đến Chủ Nhật) cho bệnh nhân suy thận với thông tin sau:
            - Tuổi: ${profile.age} tuổi, Cân nặng: ${profile.weightKg} kg
            - Chỉ số xét nghiệm: Ure = ${profile.urea} mmol/L, Creatinin = ${profile.creatinine} µmol/L, eGFR = ${profile.egfr} mL/phút/1.73m²
            - Phân độ: ${evaluation.stageTitle}
            - Phù/tiểu ít: ${if (profile.edemaPresent) "Có" else "Không"}, Nước tiểu ước tính: ${profile.urineOutputMl} ml/ngày
            - Mục tiêu dinh dưỡng mỗi ngày: Đạm khoảng ${evaluation.proteinGramsPerDay}g/ngày (${evaluation.proteinPerKgLabel}), Năng lượng ~${evaluation.caloriesPerDay} kcal, Natri < ${evaluation.sodiumMaxMg}mg, Kali < ${evaluation.potassiumMaxMg}mg, Photpho < ${evaluation.phosphorusMaxMg}mg, Nước ~${profile.waterTargetMl} ml/ngày.

            Thực phẩm hiện có trong tủ lạnh:
            $fridgeListText

            Yêu cầu:
            - Xoay vòng đa dạng các nguyên liệu trong tủ lạnh trên cho đủ 7 ngày để không bị ngán.
            - Các món thật nhanh gọn (luộc, hấp, xào nhanh ít dầu, áp chảo nhanh, canh đơn giản).
            - Định lượng rõ từng gram/ml cho từng món phù hợp mức đạm ${evaluation.proteinGramsPerDay}g/ngày.
            - Mỗi bữa 2-3 bước ngắn gọn kèm số phút từng bước.
        """.trimIndent()

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI trả về dữ liệu trống. Vui lòng thử tạo lại thực đơn.")
        }

        val root = JSONObject(rawJson)
        val nutritionNote = root.optString("nutritionNote", "").trim()
        val daysArray = root.getJSONArray("days")
        val dayNamesFallback = listOf(
            "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật"
        )

        val days = mutableListOf<DayMealPlan>()
        for (i in 0 until daysArray.length().coerceAtMost(7)) {
            val dayObj = daysArray.getJSONObject(i)
            val mealsArray = dayObj.optJSONArray("meals")
            val meals = mutableListOf<MealEntry>()
            if (mealsArray != null) {
                for (m in 0 until mealsArray.length()) {
                    val mealObj = mealsArray.getJSONObject(m)
                    val ingArray = mealObj.optJSONArray("ingredients")
                    val ingredients = mutableListOf<String>()
                    if (ingArray != null) {
                        for (k in 0 until ingArray.length()) {
                            val ing = ingArray.optString(k).trim()
                            if (ing.isNotEmpty()) ingredients.add(ing)
                        }
                    }

                    val stepsArray = mealObj.optJSONArray("steps")
                    val steps = mutableListOf<CookingStep>()
                    if (stepsArray != null) {
                        for (s in 0 until stepsArray.length()) {
                            val sObj = stepsArray.getJSONObject(s)
                            steps.add(
                                CookingStep(
                                    stepIndex = sObj.optInt("stepIndex", s + 1),
                                    instruction = sObj.optString("instruction", "").trim(),
                                    durationMinutes = sObj.optInt("durationMinutes", 3).coerceIn(1, 30),
                                    actionType = sObj.optString("actionType", "").trim().lowercase(Locale.US)
                                )
                            )
                        }
                    }

                    meals.add(
                        MealEntry(
                            mealId = "m$m",
                            mealType = mealObj.optString("mealType", "Bữa ăn").trim(),
                            mealTimeLabel = mealObj.optString("mealTimeLabel", "").trim(),
                            dishName = mealObj.optString("dishName", "").trim(),
                            portionSummary = mealObj.optString("portionSummary", "").trim(),
                            cookMinutes = mealObj.optInt("cookMinutes", 15).coerceIn(1, 45),
                            kidneyNote = mealObj.optString("kidneyNote", "").trim(),
                            ingredients = ingredients,
                            steps = steps
                        )
                    )
                }
            }

            days.add(
                DayMealPlan(
                    dayIndex = i,
                    dayName = dayObj.optString("dayName", dayNamesFallback.getOrElse(i) { "Ngày ${i + 1}" }).trim(),
                    totalProteinG = dayObj.optInt("totalProteinG", evaluation.proteinGramsPerDay),
                    totalCalories = dayObj.optInt("totalCalories", evaluation.caloriesPerDay),
                    meals = meals
                )
            )
        }

        if (days.isEmpty()) {
            throw IllegalStateException("Không tạo được danh sách ngày trong thực đơn. Vui lòng thử lại.")
        }

        val weekLabel = buildWeekLabel()
        return WeeklyMealPlan(
            id = "active",
            userId = userId,
            weekLabel = weekLabel,
            ckdStageLabel = evaluation.stageTitle,
            fridgeSummary = fridgeItems.joinToString(", ") { it.name }.take(480),
            nutritionNote = nutritionNote.take(980),
            days = days,
            completedStepKeys = emptyList(),
            completedMealKeys = emptyList()
        )
    }

    private fun buildWeekLabel(): String {
        val fmt = SimpleDateFormat("dd/MM", Locale.US)
        val cal = Calendar.getInstance()
        val start = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, 6)
        val end = fmt.format(cal.time)
        return "Thực đơn 7 ngày ($start – $end)"
    }
}
