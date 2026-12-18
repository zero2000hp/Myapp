package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class PatientProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val patientName: String = "",
    val age: Int = 62,
    val weightKg: Double = 55.0,
    val urea: Double = 9.5,
    val creatinine: Double = 165.0,
    val egfr: Double = 45.0,
    val urineOutputMl: Int = 1200,
    val edemaPresent: Boolean = false,
    val waterTargetMl: Int = 1500,
    val extraLargeFont: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FridgeItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val category: String = "vegetable",
    val quantityText: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CookingStep(
    val stepIndex: Int = 1,
    val instruction: String = "",
    val durationMinutes: Int = 3,
    val actionType: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "stepIndex" to stepIndex,
        "instruction" to instruction,
        "durationMinutes" to durationMinutes,
        "actionType" to actionType
    )
}

@Keep
@IgnoreExtraProperties
data class MealEntry(
    val mealId: String = "",
    val mealType: String = "Bữa trưa",
    val mealTimeLabel: String = "11:30",
    val dishName: String = "",
    val portionSummary: String = "",
    val cookMinutes: Int = 15,
    val kidneyNote: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<CookingStep> = emptyList()
) {
    fun toMap(): Map<String, Any> = mapOf(
        "mealId" to mealId,
        "mealType" to mealType,
        "mealTimeLabel" to mealTimeLabel,
        "dishName" to dishName,
        "portionSummary" to portionSummary,
        "cookMinutes" to cookMinutes,
        "kidneyNote" to kidneyNote,
        "ingredients" to ingredients,
        "steps" to steps.map { it.toMap() }
    )
}

@Keep
@IgnoreExtraProperties
data class DayMealPlan(
    val dayIndex: Int = 0,
    val dayName: String = "Thứ Hai",
    val totalProteinG: Int = 40,
    val totalCalories: Int = 1650,
    val meals: List<MealEntry> = emptyList()
) {
    fun toMap(): Map<String, Any> = mapOf(
        "dayIndex" to dayIndex,
        "dayName" to dayName,
        "totalProteinG" to totalProteinG,
        "totalCalories" to totalCalories,
        "meals" to meals.map { it.toMap() }
    )
}

@Keep
@IgnoreExtraProperties
data class WeeklyMealPlan(
    @DocumentId val id: String = "",
    val userId: String = "",
    val weekLabel: String = "",
    val ckdStageLabel: String = "",
    val fridgeSummary: String = "",
    val nutritionNote: String = "",
    val days: List<DayMealPlan> = emptyList(),
    val completedStepKeys: List<String> = emptyList(),
    val completedMealKeys: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WaterDayLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val targetMl: Int = 1500,
    val consumedMl: Int = 0,
    val completedSlotIds: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReminderSchedule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val reminderType: String = "water", // "meal" or "water"
    val hour: Int = 7,
    val minute: Int = 0,
    val amountMl: Int = 200,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

fun stepCompletionKey(dayIndex: Int, mealId: String, stepIndex: Int): String =
    "d${dayIndex}_${mealId}_s${stepIndex}"

fun mealCompletionKey(dayIndex: Int, mealId: String): String =
    "d${dayIndex}_${mealId}"
