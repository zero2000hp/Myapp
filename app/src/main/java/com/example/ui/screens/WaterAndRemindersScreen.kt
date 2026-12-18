package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.domain.RenalClinicalEngine
import com.example.model.PatientProfile
import com.example.model.ReminderSchedule
import com.example.model.UiState
import com.example.model.WaterDayLog
import com.example.notifications.ReminderScheduler

@Composable
fun WaterAndRemindersScreen(
    profile: PatientProfile,
    waterLogState: UiState<WaterDayLog?>,
    remindersState: UiState<List<ReminderSchedule>>,
    onToggleWaterTick: (ReminderSchedule, List<ReminderSchedule>) -> Unit,
    onToggleReminderEnabled: (String, Boolean) -> Unit,
    onSaveReminder: (ReminderSchedule) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (granted) {
            onShowToast("Đã bật quyền thông báo nhắc giờ ăn và uống nước!")
        } else {
            onShowToast("Bạn chưa cấp quyền thông báo. Có thể bật lại trong Cài đặt máy.")
        }
    }

    var editingReminder by remember { mutableStateOf<ReminderSchedule?>(null) }

    val allReminders = (remindersState as? UiState.Success)?.data.orEmpty()
    val waterReminders = allReminders.filter { it.reminderType == "water" }
    val mealReminders = allReminders.filter { it.reminderType == "meal" }

    val waterLog = (waterLogState as? UiState.Success)?.data
    val completedSlotIds = waterLog?.completedSlotIds.orEmpty()
    val targetMl = profile.waterTargetMl.coerceIn(300, 3500)
    val consumedMl = waterLog?.consumedMl ?: 0
    val progress = (consumedMl.toFloat() / targetMl.toFloat()).coerceIn(0f, 1f)
    val overLimit = consumedMl > targetMl

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Daily Hydration Progress Card (in Liters & ml)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (overLimit) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                ),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                )
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WaterDrop,
                            contentDescription = null,
                            tint = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(34.dp)
                        )
                        Column {
                            Text(
                                text = "Lượng nước uống hôm nay",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (overLimit) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                }
                            )
                            Text(
                                text = "Đã đánh dấu ${completedSlotIds.size}/${waterReminders.size} lần uống",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "${RenalClinicalEngine.formatLiters(consumedMl)} / ${RenalClinicalEngine.formatLiters(targetMl)}",
                        style = MaterialTheme.typography.headlineLarge,
                        color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    )

                    Text(
                        text = "Tương đương $consumedMl ml / $targetMl ml giới hạn an toàn cho thận",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surface
                    )

                    if (overLimit) {
                        Text(
                            text = "Lưu ý: Đã vượt mục tiêu nước hôm nay. Hạn chế uống thêm để tránh phù và nặng thận.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // 2. Notification Permission & Quick Test Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (hasNotificationPermission) {
                                Icons.Filled.NotificationsActive
                            } else {
                                Icons.Filled.NotificationsOff
                            },
                            contentDescription = null,
                            tint = if (hasNotificationPermission) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = if (hasNotificationPermission) {
                                "Thông báo nhắc giờ đang hoạt động"
                            } else {
                                "Cần bật quyền thông báo để nhắc giờ"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Button(
                                onClick = {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("request_notification_permission_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    "Bật thông báo",
                                    style = MaterialTheme.typography.labelLarge,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    val firstCup = waterReminders.firstOrNull()?.amountMl ?: 250
                                    val sent = ReminderScheduler.sendTestNotificationNow(context, firstCup)
                                    if (sent) {
                                        onShowToast("Đã gửi thông báo thử! Hãy xem thanh thông báo trên máy.")
                                    } else {
                                        onShowToast("Chưa có quyền gửi thông báo.")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("test_notification_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    "Thử gửi thông báo ngay",
                                    style = MaterialTheme.typography.labelLarge,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Water Intake Slots Section (Tick every cup in Liters!)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Các lần uống nước",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        editingReminder = ReminderSchedule(
                            id = "",
                            title = "Lần uống nước mới",
                            reminderType = "water",
                            hour = 10,
                            minute = 30,
                            amountMl = 200,
                            enabled = true,
                            sortOrder = 20 + waterReminders.size
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_water_slot_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Thêm", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }

        items(items = waterReminders, key = { it.id }) { slot ->
            val drank = completedSlotIds.contains(slot.id)
            WaterSlotCard(
                slot = slot,
                drank = drank,
                onToggleTick = { onToggleWaterTick(slot, waterReminders) },
                onToggleAlarm = { enabled -> onToggleReminderEnabled(slot.id, enabled) },
                onEdit = { editingReminder = slot }
            )
        }

        // 4. Meal Reminders Section
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Nhắc giờ bữa ăn",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        editingReminder = ReminderSchedule(
                            id = "",
                            title = "Bữa phụ nhẹ",
                            reminderType = "meal",
                            hour = 15,
                            minute = 30,
                            amountMl = 0,
                            enabled = true,
                            sortOrder = 5 + mealReminders.size
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_meal_reminder_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Thêm", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }

        items(items = mealReminders, key = { it.id }) { mealRem ->
            MealReminderCard(
                reminder = mealRem,
                onToggleAlarm = { enabled -> onToggleReminderEnabled(mealRem.id, enabled) },
                onEdit = { editingReminder = mealRem }
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    editingReminder?.let { target ->
        ReminderEditDialog(
            initial = target,
            onDismiss = { editingReminder = null },
            onSave = { updated ->
                onSaveReminder(updated)
                editingReminder = null
            },
            onDelete = if (target.id.isNotBlank()) {
                {
                    onDeleteReminder(target.id)
                    editingReminder = null
                }
            } else {
                null
            }
        )
    }
}

@Composable
private fun WaterSlotCard(
    slot: ReminderSchedule,
    drank: Boolean,
    onToggleTick: () -> Unit,
    onToggleAlarm: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (drank) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (drank) 2.dp else 1.5.dp,
            color = if (drank) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondary
                    ) {
                        Text(
                            text = RenalClinicalEngine.formatTime(slot.hour, slot.minute),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Column {
                        Text(
                            text = slot.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Uống ${RenalClinicalEngine.formatLiters(slot.amountMl)} (${slot.amountMl} ml)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Chỉnh sửa ${slot.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Button(
                    onClick = onToggleTick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("water_tick_${slot.id}"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (drank) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                ) {
                    Icon(
                        imageVector = if (drank) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (drank) "ĐÃ UỐNG ✓" else "Đánh dấu đã uống",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Nhắc",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = slot.enabled,
                        onCheckedChange = onToggleAlarm
                    )
                }
            }
        }
    }
}

@Composable
private fun MealReminderCard(
    reminder: ReminderSchedule,
    onToggleAlarm: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Restaurant,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(30.dp)
                )
                Column {
                    Text(
                        text = reminder.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Giờ ăn: ${RenalClinicalEngine.formatTime(reminder.hour, reminder.minute)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Đổi giờ ${reminder.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }

            Switch(
                checked = reminder.enabled,
                onCheckedChange = onToggleAlarm
            )
        }
    }
}

@Composable
private fun ReminderEditDialog(
    initial: ReminderSchedule,
    onDismiss: () -> Unit,
    onSave: (ReminderSchedule) -> Unit,
    onDelete: (() -> Unit)?
) {
    var title by remember { mutableStateOf(initial.title) }
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var amountMlText by remember { mutableStateOf(initial.amountMl.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial.reminderType == "water") "Chỉnh lịch uống nước" else "Chỉnh giờ nhắc bữa ăn",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên lịch nhắc") },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Chọn giờ nhắc (${RenalClinicalEngine.formatTime(hour, minute)})",
                    style = MaterialTheme.typography.titleSmall
                )
                // Stack hour & minute steppers vertically so they never overflow on narrow 360dp dialogs
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TimeStepperBox(
                        label = "Giờ",
                        value = hour,
                        onDecrement = { hour = if (hour <= 0) 23 else hour - 1 },
                        onIncrement = { hour = if (hour >= 23) 0 else hour + 1 },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TimeStepperBox(
                        label = "Phút",
                        value = minute,
                        onDecrement = { minute = (minute + 45) % 60 },
                        onIncrement = { minute = (minute + 15) % 60 },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (initial.reminderType == "water") {
                    val mlPreview = amountMlText.toIntOrNull()?.coerceIn(50, 1000) ?: 200
                    OutlinedTextField(
                        value = amountMlText,
                        onValueChange = { amountMlText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Lượng nước mỗi lần (ml)") },
                        supportingText = {
                            Text(
                                text = "= ${RenalClinicalEngine.formatLiters(mlPreview)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Xóa lịch nhắc này", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ml = if (initial.reminderType == "water") {
                        amountMlText.toIntOrNull()?.coerceIn(50, 1000) ?: 200
                    } else {
                        0
                    }
                    onSave(
                        initial.copy(
                            title = title.trim().ifEmpty { initial.title },
                            hour = hour,
                            minute = minute,
                            amountMl = ml
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Lưu lại", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Hủy", style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}

@Composable
private fun TimeStepperBox(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.titleSmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDecrement,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(48.dp)
                ) {
                    Text("-", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    text = String.format(java.util.Locale.US, "%02d", value),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(
                    onClick = onIncrement,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(48.dp)
                ) {
                    Text("+", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}
