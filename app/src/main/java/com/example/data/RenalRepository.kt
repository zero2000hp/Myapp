package com.example.data

import android.content.Context
import com.example.R
import com.example.domain.RenalClinicalEngine
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.example.model.CookingStep
import com.example.model.DayMealPlan
import com.example.model.FridgeItem
import com.example.model.MealEntry
import com.example.model.PatientProfile
import com.example.model.ReminderSchedule
import com.example.model.WaterDayLog
import com.example.model.WeeklyMealPlan
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RenalRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Vui lòng đăng nhập Google trước khi truy cập dữ liệu.")
    }

    fun todayDateKey(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date())
    }

    // --- 1. PATIENT PROFILE ---

    fun observeProfile(userId: String): Flow<PatientProfile?> = flow {
        val path = "users/$userId/profile/current"
        emitAll(
            db.collection("users").document(userId)
                .collection("profile").document("current")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            PatientProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.GET, path)
                    throw error
                }
        )
    }

    suspend fun saveProfile(profile: PatientProfile): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profile/current"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("profile").document("current")
            docPath = docRef.path

            val safeName = profile.patientName.trim().take(80)
            val safeAge = profile.age.coerceIn(1, 120)
            val safeWeight = profile.weightKg.coerceIn(20.0, 250.0)
            val safeUrea = profile.urea.coerceIn(0.0, 100.0)
            val safeCreatinine = profile.creatinine.coerceIn(0.0, 2500.0)
            val safeEgfr = profile.egfr.coerceIn(1.0, 180.0)
            val safeUrine = profile.urineOutputMl.coerceIn(0, 5000)
            val safeWaterTarget = profile.waterTargetMl.coerceIn(300, 3500)

            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "patientName" to safeName,
                        "age" to safeAge,
                        "weightKg" to safeWeight,
                        "urea" to safeUrea,
                        "creatinine" to safeCreatinine,
                        "egfr" to safeEgfr,
                        "urineOutputMl" to safeUrine,
                        "edemaPresent" to profile.edemaPresent,
                        "waterTargetMl" to safeWaterTarget,
                        "extraLargeFont" to profile.extraLargeFont,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "patientName" to safeName,
                        "age" to safeAge,
                        "weightKg" to safeWeight,
                        "urea" to safeUrea,
                        "creatinine" to safeCreatinine,
                        "egfr" to safeEgfr,
                        "urineOutputMl" to safeUrine,
                        "edemaPresent" to profile.edemaPresent,
                        "waterTargetMl" to safeWaterTarget,
                        "extraLargeFont" to profile.extraLargeFont,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleExtraLargeFont(enabled: Boolean, fallbackProfile: PatientProfile): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profile/current"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("profile").document("current")
            docPath = docRef.path
            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "extraLargeFont" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(Unit)
            } else {
                saveProfile(fallbackProfile.copy(extraLargeFont = enabled))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- 2. FRIDGE ITEMS ---

    fun observeFridgeItems(userId: String): Flow<List<FridgeItem>> = flow {
        val path = "users/$userId/fridge_items"
        emitAll(
            db.collection("users").document(userId)
                .collection("fridge_items")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FridgeItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun addFridgeItem(name: String, category: String, quantityText: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fridge_items"
        return try {
            val uid = requireUserId()
            val safeName = name.trim().take(80)
            require(safeName.isNotEmpty()) { "Tên thực phẩm không được để trống." }
            val safeCategory = if (category in listOf("protein", "vegetable", "carb", "fruit", "other")) {
                category
            } else {
                "other"
            }
            val safeQty = quantityText.trim().take(40)

            val docRef = db.collection("users").document(uid)
                .collection("fridge_items").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "name" to safeName,
                    "category" to safeCategory,
                    "quantityText" to safeQty,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteFridgeItem(itemId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fridge_items/$itemId"
        return try {
            val uid = requireUserId()
            require(itemId.isNotBlank()) { "Mã thực phẩm không hợp lệ." }
            val docRef = db.collection("users").document(uid)
                .collection("fridge_items").document(itemId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- 3. WEEKLY MEAL PLAN ---

    fun observeActiveWeeklyPlan(userId: String): Flow<WeeklyMealPlan?> = flow {
        val path = "users/$userId/weekly_plans/active"
        emitAll(
            db.collection("users").document(userId)
                .collection("weekly_plans").document("active")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) parseWeeklyPlanSnapshot(snapshot) else null
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.GET, path)
                    throw error
                }
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseWeeklyPlanSnapshot(snapshot: DocumentSnapshot): WeeklyMealPlan {
        val data = snapshot.data ?: return WeeklyMealPlan(id = snapshot.id)
        val rawDays = (data["days"] as? List<*>) ?: emptyList<Any>()
        val parsedDays = rawDays.mapIndexedNotNull { idx, item ->
            val dayMap = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
            val rawMeals = (dayMap["meals"] as? List<*>) ?: emptyList<Any>()
            val parsedMeals = rawMeals.mapIndexedNotNull { mealIdx, mItem ->
                val mMap = mItem as? Map<String, Any?> ?: return@mapIndexedNotNull null
                val rawIngredients = (mMap["ingredients"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                val rawSteps = (mMap["steps"] as? List<*>) ?: emptyList<Any>()
                val parsedSteps = rawSteps.mapIndexedNotNull { sIdx, sItem ->
                    val sMap = sItem as? Map<String, Any?> ?: return@mapIndexedNotNull null
                    CookingStep(
                        stepIndex = (sMap["stepIndex"] as? Number)?.toInt() ?: (sIdx + 1),
                        instruction = sMap["instruction"]?.toString().orEmpty(),
                        durationMinutes = (sMap["durationMinutes"] as? Number)?.toInt() ?: 3
                    )
                }
                MealEntry(
                    mealId = mMap["mealId"]?.toString()?.takeIf { it.isNotBlank() } ?: "m$mealIdx",
                    mealType = mMap["mealType"]?.toString() ?: "Bữa ăn",
                    mealTimeLabel = mMap["mealTimeLabel"]?.toString() ?: "",
                    dishName = mMap["dishName"]?.toString() ?: "",
                    portionSummary = mMap["portionSummary"]?.toString() ?: "",
                    cookMinutes = (mMap["cookMinutes"] as? Number)?.toInt() ?: 15,
                    kidneyNote = mMap["kidneyNote"]?.toString() ?: "",
                    ingredients = rawIngredients,
                    steps = parsedSteps
                )
            }
            DayMealPlan(
                dayIndex = (dayMap["dayIndex"] as? Number)?.toInt() ?: idx,
                dayName = dayMap["dayName"]?.toString() ?: "Ngày ${idx + 1}",
                totalProteinG = (dayMap["totalProteinG"] as? Number)?.toInt() ?: 40,
                totalCalories = (dayMap["totalCalories"] as? Number)?.toInt() ?: 1600,
                meals = parsedMeals
            )
        }

        val completedSteps = (data["completedStepKeys"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
        val completedMeals = (data["completedMealKeys"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()

        return WeeklyMealPlan(
            id = snapshot.id,
            userId = data["userId"]?.toString().orEmpty(),
            weekLabel = data["weekLabel"]?.toString().orEmpty(),
            ckdStageLabel = data["ckdStageLabel"]?.toString().orEmpty(),
            fridgeSummary = data["fridgeSummary"]?.toString().orEmpty(),
            nutritionNote = data["nutritionNote"]?.toString().orEmpty(),
            days = parsedDays,
            completedStepKeys = completedSteps,
            completedMealKeys = completedMeals,
            createdAt = snapshot.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }

    suspend fun saveWeeklyMealPlan(plan: WeeklyMealPlan): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/weekly_plans/active"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("weekly_plans").document("active")
            docPath = docRef.path

            val safeDays = plan.days.take(7).map { it.toMap() }
            require(safeDays.isNotEmpty()) { "Thực đơn tuần không được trống." }

            val safeWeekLabel = plan.weekLabel.trim().ifEmpty { "Thực đơn tuần mới" }.take(100)
            val safeStage = plan.ckdStageLabel.trim().ifEmpty { "Suy thận mạn" }.take(80)
            val safeFridge = plan.fridgeSummary.trim().take(500)
            val safeNote = plan.nutritionNote.trim().take(1000)

            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "weekLabel" to safeWeekLabel,
                        "ckdStageLabel" to safeStage,
                        "fridgeSummary" to safeFridge,
                        "nutritionNote" to safeNote,
                        "days" to safeDays,
                        "completedStepKeys" to emptyList<String>(),
                        "completedMealKeys" to emptyList<String>(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "weekLabel" to safeWeekLabel,
                        "ckdStageLabel" to safeStage,
                        "fridgeSummary" to safeFridge,
                        "nutritionNote" to safeNote,
                        "days" to safeDays,
                        "completedStepKeys" to emptyList<String>(),
                        "completedMealKeys" to emptyList<String>(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMealStepProgress(
        completedStepKeys: List<String>,
        completedMealKeys: List<String>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/weekly_plans/active"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("weekly_plans").document("active")
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "completedStepKeys" to completedStepKeys.distinct().take(300),
                    "completedMealKeys" to completedMealKeys.distinct().take(40),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- 4. DAILY WATER LOG ---

    fun observeTodayWaterLog(userId: String, dateKey: String): Flow<WaterDayLog?> = flow {
        val path = "users/$userId/water_logs/$dateKey"
        emitAll(
            db.collection("users").document(userId)
                .collection("water_logs").document(dateKey)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            WaterDayLog::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.GET, path)
                    throw error
                }
        )
    }

    suspend fun saveTodayWaterLog(
        dateKey: String,
        targetMl: Int,
        consumedMl: Int,
        completedSlotIds: List<String>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/water_logs/$dateKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("water_logs").document(dateKey)
            docPath = docRef.path

            val safeTarget = targetMl.coerceIn(300, 3500)
            val safeConsumed = consumedMl.coerceIn(0, 6000)
            val safeSlots = completedSlotIds.distinct().take(30)

            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "targetMl" to safeTarget,
                        "consumedMl" to safeConsumed,
                        "completedSlotIds" to safeSlots,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "dateKey" to dateKey,
                        "targetMl" to safeTarget,
                        "consumedMl" to safeConsumed,
                        "completedSlotIds" to safeSlots,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- 5. MEAL & WATER REMINDERS ---

    fun observeReminders(userId: String): Flow<List<ReminderSchedule>> = flow {
        val path = "users/$userId/reminders"
        emitAll(
            db.collection("users").document(userId)
                .collection("reminders")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ReminderSchedule::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(compareBy<ReminderSchedule> { it.hour }.thenBy { it.minute }.thenBy { it.sortOrder })
                }
                .catch { error ->
                    logStreamErrorIfActive(error, userId, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun seedDefaultRemindersIfEmpty(waterTargetMl: Int): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("reminders")
            docPath = colRef.path
            val existing = colRef.limit(1).get().await()
            if (!existing.isEmpty) return Result.success(Unit)

            val defaults = RenalClinicalEngine.defaultRemindersForTarget(uid, waterTargetMl)
            val batch = db.batch()
            defaults.forEach { reminder ->
                val ref = colRef.document(reminder.id)
                batch.set(
                    ref,
                    mapOf(
                        "userId" to uid,
                        "title" to reminder.title.take(80),
                        "reminderType" to reminder.reminderType,
                        "hour" to reminder.hour.coerceIn(0, 23),
                        "minute" to reminder.minute.coerceIn(0, 59),
                        "amountMl" to reminder.amountMl.coerceIn(0, 1000),
                        "enabled" to reminder.enabled,
                        "sortOrder" to reminder.sortOrder.coerceIn(0, 100),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertReminder(reminder: ReminderSchedule): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("reminders")
            val docRef = if (reminder.id.isNotBlank()) colRef.document(reminder.id) else colRef.document()
            docPath = docRef.path

            val safeTitle = reminder.title.trim().take(80)
            require(safeTitle.isNotEmpty()) { "Tên lịch nhắc không được trống." }
            val safeType = if (reminder.reminderType == "meal") "meal" else "water"
            val safeHour = reminder.hour.coerceIn(0, 23)
            val safeMinute = reminder.minute.coerceIn(0, 59)
            val safeAmount = if (safeType == "water") reminder.amountMl.coerceIn(50, 1000) else 0
            val safeOrder = reminder.sortOrder.coerceIn(0, 100)

            val exists = docRef.get().await().exists()
            if (exists) {
                docRef.update(
                    mapOf(
                        "title" to safeTitle,
                        "reminderType" to safeType,
                        "hour" to safeHour,
                        "minute" to safeMinute,
                        "amountMl" to safeAmount,
                        "enabled" to reminder.enabled,
                        "sortOrder" to safeOrder,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "title" to safeTitle,
                        "reminderType" to safeType,
                        "hour" to safeHour,
                        "minute" to safeMinute,
                        "amountMl" to safeAmount,
                        "enabled" to reminder.enabled,
                        "sortOrder" to safeOrder,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleReminderEnabled(reminderId: String, enabled: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/$reminderId"
        return try {
            val uid = requireUserId()
            require(reminderId.isNotBlank()) { "Mã lịch nhắc không hợp lệ." }
            val docRef = db.collection("users").document(uid)
                .collection("reminders").document(reminderId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReminder(reminderId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/$reminderId"
        return try {
            val uid = requireUserId()
            require(reminderId.isNotBlank()) { "Mã lịch nhắc không hợp lệ." }
            val docRef = db.collection("users").document(uid)
                .collection("reminders").document(reminderId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        expectedUid: String,
        opType: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, opType, path)
        }
    }
}
