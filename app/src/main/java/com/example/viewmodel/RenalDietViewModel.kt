package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.RenalMealPlanGenerator
import com.example.data.RenalRepository
import com.example.domain.RenalClinicalEngine
import com.example.model.FridgeItem
import com.example.model.PatientProfile
import com.example.model.ReminderSchedule
import com.example.model.UiState
import com.example.model.WaterDayLog
import com.example.model.WeeklyMealPlan
import com.example.model.mealCompletionKey
import com.example.model.stepCompletionKey
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AiPlanGenerationState {
    data object Idle : AiPlanGenerationState
    data object Generating : AiPlanGenerationState
    data object Success : AiPlanGenerationState
    data class Error(val message: String) : AiPlanGenerationState
}

class RenalDietViewModel(
    private val repository: RenalRepository,
    private val mealPlanGenerator: RenalMealPlanGenerator,
    private val currentUserId: String
) : ViewModel() {

    private val todayKey: String = repository.todayDateKey()

    val profileState: StateFlow<UiState<PatientProfile?>> = repository.observeProfile(currentUserId)
        .map<PatientProfile?, UiState<PatientProfile?>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFlowError("hồ sơ sức khỏe", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val fridgeState: StateFlow<UiState<List<FridgeItem>>> = repository.observeFridgeItems(currentUserId)
        .map<List<FridgeItem>, UiState<List<FridgeItem>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFlowError("danh sách tủ lạnh", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val weeklyPlanState: StateFlow<UiState<WeeklyMealPlan?>> = repository.observeActiveWeeklyPlan(currentUserId)
        .map<WeeklyMealPlan?, UiState<WeeklyMealPlan?>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFlowError("thực đơn tuần", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val waterLogState: StateFlow<UiState<WaterDayLog?>> = repository.observeTodayWaterLog(currentUserId, todayKey)
        .map<WaterDayLog?, UiState<WaterDayLog?>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFlowError("nhật ký uống nước", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val remindersState: StateFlow<UiState<List<ReminderSchedule>>> = repository.observeReminders(currentUserId)
        .map<List<ReminderSchedule>, UiState<List<ReminderSchedule>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFlowError("lịch nhắc thông báo", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _aiGenerationState = MutableStateFlow<AiPlanGenerationState>(AiPlanGenerationState.Idle)
    val aiGenerationState: StateFlow<AiPlanGenerationState> = _aiGenerationState.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.seedDefaultRemindersIfEmpty(waterTargetMl = 1500)
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun resetAiState() {
        _aiGenerationState.value = AiPlanGenerationState.Idle
    }

    fun savePatientProfile(profile: PatientProfile) {
        viewModelScope.launch {
            val result = repository.saveProfile(profile.copy(userId = currentUserId))
            result.onSuccess {
                _feedbackMessage.value = "Đã lưu hồ sơ sức khỏe và cập nhật mục tiêu dinh dưỡng."
            }.onFailure { error ->
                _feedbackMessage.value = "Lỗi lưu hồ sơ: ${error.localizedMessage ?: "Vui lòng thử lại."}"
            }
        }
    }

    fun toggleExtraLargeFont(enabled: Boolean) {
        val current = (profileState.value as? UiState.Success)?.data ?: PatientProfile(userId = currentUserId)
        viewModelScope.launch {
            val result = repository.toggleExtraLargeFont(enabled, current)
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể lưu cỡ chữ: ${error.localizedMessage ?: "Thử lại sau."}"
            }
        }
    }

    fun addFridgeItem(name: String, category: String, quantityText: String) {
        if (name.isBlank()) {
            _feedbackMessage.value = "Vui lòng nhập tên thực phẩm trong tủ lạnh."
            return
        }
        viewModelScope.launch {
            val result = repository.addFridgeItem(name, category, quantityText)
            result.onSuccess {
                _feedbackMessage.value = "Đã thêm \"$name\" vào tủ lạnh."
            }.onFailure { error ->
                _feedbackMessage.value = "Lỗi thêm thực phẩm: ${error.localizedMessage ?: "Vui lòng thử lại."}"
            }
        }
    }

    fun deleteFridgeItem(itemId: String) {
        viewModelScope.launch {
            val result = repository.deleteFridgeItem(itemId)
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể xóa thực phẩm: ${error.localizedMessage ?: "Thử lại sau."}"
            }
        }
    }

    fun generateWeeklyPlanFromFridge(onPlanReady: () -> Unit = {}) {
        val fridgeItems = (fridgeState.value as? UiState.Success)?.data.orEmpty()
        if (fridgeItems.isEmpty()) {
            _aiGenerationState.value = AiPlanGenerationState.Error(
                "Tủ lạnh hiện đang trống. Hãy chọn hoặc nhập ít nhất 2-3 nguyên liệu trước khi tạo thực đơn 7 ngày."
            )
            return
        }

        val profile = (profileState.value as? UiState.Success)?.data ?: PatientProfile(userId = currentUserId)
        val evaluation = RenalClinicalEngine.evaluate(profile)

        viewModelScope.launch {
            _aiGenerationState.value = AiPlanGenerationState.Generating
            try {
                val generatedPlan = mealPlanGenerator.generateWeeklyPlan(
                    userId = currentUserId,
                    profile = profile,
                    evaluation = evaluation,
                    fridgeItems = fridgeItems
                )
                val saveResult = repository.saveWeeklyMealPlan(generatedPlan)
                saveResult.onSuccess {
                    _aiGenerationState.value = AiPlanGenerationState.Success
                    _feedbackMessage.value = "Đã tạo xong thực đơn 7 ngày phù hợp ${evaluation.stageCode}!"
                    onPlanReady()
                }.onFailure { saveError ->
                    _aiGenerationState.value = AiPlanGenerationState.Error(
                        "Tạo thực đơn thành công nhưng lưu thất bại: ${saveError.localizedMessage ?: "Thử lại sau."}"
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI weekly plan generation timed out", e)
                _aiGenerationState.value = AiPlanGenerationState.Error(
                    "Quá thời gian kết nối AI. Vui lòng kiểm tra mạng và bấm tạo lại thực đơn."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI weekly plan generation failed", e)
                _aiGenerationState.value = AiPlanGenerationState.Error(
                    e.localizedMessage ?: "Không thể tạo thực đơn AI lúc này. Vui lòng thử lại."
                )
            }
        }
    }

    fun toggleCookingStep(dayIndex: Int, mealId: String, stepIndex: Int, totalStepsInMeal: Int) {
        val plan = (weeklyPlanState.value as? UiState.Success)?.data ?: return
        val key = stepCompletionKey(dayIndex, mealId, stepIndex)
        val updatedSteps = plan.completedStepKeys.toMutableList()
        if (updatedSteps.contains(key)) {
            updatedSteps.remove(key)
        } else {
            updatedSteps.add(key)
        }

        // Automatically mark meal complete if all steps are ticked
        val mKey = mealCompletionKey(dayIndex, mealId)
        val updatedMeals = plan.completedMealKeys.toMutableList()
        val completedForMeal = (1..totalStepsInMeal).count { idx ->
            updatedSteps.contains(stepCompletionKey(dayIndex, mealId, idx))
        }
        if (totalStepsInMeal > 0 && completedForMeal == totalStepsInMeal) {
            if (!updatedMeals.contains(mKey)) updatedMeals.add(mKey)
        } else {
            updatedMeals.remove(mKey)
        }

        viewModelScope.launch {
            val result = repository.updateMealStepProgress(updatedSteps, updatedMeals)
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể lưu tiến độ bước nấu: ${error.localizedMessage ?: ""}"
            }
        }
    }

    fun toggleWaterSlotTick(reminder: ReminderSchedule, allWaterReminders: List<ReminderSchedule>) {
        val profile = (profileState.value as? UiState.Success)?.data ?: PatientProfile(userId = currentUserId)
        val currentLog = (waterLogState.value as? UiState.Success)?.data
        val targetMl = profile.waterTargetMl.coerceIn(300, 3500)

        val completedIds = currentLog?.completedSlotIds?.toMutableList() ?: mutableListOf()
        if (completedIds.contains(reminder.id)) {
            completedIds.remove(reminder.id)
        } else {
            completedIds.add(reminder.id)
        }

        val amountById = allWaterReminders.associate { it.id to it.amountMl }
        val consumedMl = completedIds.sumOf { id -> amountById[id] ?: 0 }

        viewModelScope.launch {
            val result = repository.saveTodayWaterLog(
                dateKey = todayKey,
                targetMl = targetMl,
                consumedMl = consumedMl,
                completedSlotIds = completedIds
            )
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể lưu lần uống nước: ${error.localizedMessage ?: ""}"
            }
        }
    }

    fun toggleReminderNotification(reminderId: String, enabled: Boolean) {
        viewModelScope.launch {
            val result = repository.toggleReminderEnabled(reminderId, enabled)
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể cập nhật thông báo: ${error.localizedMessage ?: ""}"
            }
        }
    }

    fun saveReminder(reminder: ReminderSchedule) {
        viewModelScope.launch {
            val result = repository.upsertReminder(reminder.copy(userId = currentUserId))
            result.onSuccess {
                _feedbackMessage.value = "Đã lưu lịch nhắc \"${reminder.title}\"."
            }.onFailure { error ->
                _feedbackMessage.value = "Lỗi lưu lịch nhắc: ${error.localizedMessage ?: ""}"
            }
        }
    }

    fun deleteReminder(reminderId: String) {
        viewModelScope.launch {
            val result = repository.deleteReminder(reminderId)
            result.onFailure { error ->
                _feedbackMessage.value = "Không thể xóa lịch nhắc: ${error.localizedMessage ?: ""}"
            }
        }
    }

    private fun unwrapFlowError(label: String, error: Throwable): UiState.Error {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing $label", rootError)
        return UiState.Error(rootError.localizedMessage ?: "Không thể tải $label.")
    }

    private companion object {
        const val TAG = "RenalDietVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
