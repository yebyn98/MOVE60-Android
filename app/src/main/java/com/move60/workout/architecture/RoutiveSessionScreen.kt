package com.move60.workout.architecture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.move60.workout.domain.StageKind
import com.move60.workout.domain.CardioMetrics
import com.move60.workout.domain.StageReadiness
import com.move60.workout.ui.Move60Button
import com.move60.workout.ui.Move60Card

internal fun formatMmSs(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

/**
 * ROUTIVE_4 workout progress (4 fixed stages). Driven only by the real stored session: planned time is a guide and never
 * moves or ends a stage by itself; unknown planned time is shown as "미정", never 0. Heart rate and notifications arrive
 * with the watch/notification phase, so nothing is shown for them here.
 */
@Composable
fun RoutiveSessionScreen(
    onBack: () -> Unit,
    onResult: (sessionId: String) -> Unit,
    viewModel: RoutiveSessionViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var confirmSkipLast by rememberSaveable { mutableStateOf(false) }
    val outcome = state.outcome
    LaunchedEffect(outcome) { if (outcome is RoutiveOutcome.ResultReady) onResult(outcome.sessionId) }
    val active = state.load == RoutiveLoad.ACTIVE && !state.over

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScreenTopBar(if (state.paused) "운동 일시정지" else "오늘의 운동", onBack, backTag = "routive_back") },
        bottomBar = {
            if (active) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).testTag("routive_bar")) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.paused) {
                        Move60Button(onClick = { confirmEnd = true }, primary = false, modifier = Modifier.weight(1f).testTag("routive_end")) { Text("운동 종료") }
                        Move60Button(onClick = viewModel::playPause, modifier = Modifier.weight(1f).testTag("routive_resume")) { Text("운동 재개") }
                    } else {
                        Move60Button(onClick = viewModel::playPause, primary = false, modifier = Modifier.weight(1f).testTag("routive_pause")) { Text("일시정지") }
                        Move60Button(onClick = viewModel::next, modifier = Modifier.weight(1.4f).testTag("routive_next")) { Text(if (state.isLast) "운동 완료" else "다음 단계") }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("이번 운동 누적 시간", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text(formatMmSs(state.totalSeconds), fontWeight = FontWeight.Bold, modifier = Modifier.testTag("routive_total_time"))
                }
            }
        }
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).testTag("routive_session"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                state.load == RoutiveLoad.LOADING -> Text("불러오는 중…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.load == RoutiveLoad.NONE -> EndNotice("routive_none", "진행 중인 운동이 없어요.", "저장한 루틴에서 운동을 시작할 수 있어요.", onBack)
                state.over -> when (outcome) {
                    RoutiveOutcome.NotRecorded -> EndNotice("routive_not_recorded", "기록하지 않았어요.",
                        "운동이 1분 미만이고 완료한 세트가 없어서 기록 대상이 아니에요.", onBack)
                    RoutiveOutcome.RetryLater -> EndNotice("routive_retry_later", "기록을 안전하게 보관했어요.",
                        "지금은 저장을 마치지 못했어요. 앱을 다시 열면 자동으로 다시 시도해요.", onBack)
                    else -> Text("기록을 저장하는 중…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("routive_saving"))
                }
                else -> ActiveContent(state, viewModel, onSkipLast = { confirmSkipLast = true })
            }
        }
    }

    if (confirmSkipLast) AlertDialog(
        onDismissRequest = { confirmSkipLast = false },
        modifier = Modifier.testTag("routive_skip_last_dialog"),
        title = { Text("마무리를 생략하고 운동을 완료할까요?") },
        text = { Text("마무리 단계는 생략한 것으로 기록하고, 지금까지의 실제 운동 시간과 완료한 세트를 저장해요.") },
        confirmButton = { TextButton(onClick = { confirmSkipLast = false; viewModel.skip() }, modifier = Modifier.heightIn(min = 48.dp).testTag("routive_skip_last_confirm")) { Text("생략하고 완료") } },
        dismissButton = { TextButton(onClick = { confirmSkipLast = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("계속하기") } }
    )

    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        modifier = Modifier.testTag("routive_end_dialog"),
        title = { Text("운동을 종료할까요?") },
        text = { Text("지금까지 수행한 내용이 기록돼요.") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; viewModel.endEarly() }, modifier = Modifier.heightIn(min = 48.dp).testTag("routive_end_confirm")) { Text("운동 종료") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("계속 운동") } }
    )
}

@Composable
private fun EndNotice(tag: String, title: String, body: String, onClose: () -> Unit) {
    Move60Card(Modifier.testTag(tag)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Move60Button(onClick = onClose, primary = false, modifier = Modifier.fillMaxWidth().testTag("${tag}_close")) { Text("닫기") }
    }
}

@Composable
private fun ActiveContent(state: RoutiveSessionUiState, vm: RoutiveSessionViewModel, onSkipLast: () -> Unit) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Text(if (state.running) "● 진행 중" else "● 일시정지", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
        modifier = Modifier.testTag("routive_status"))
    Text("${state.stageIndex + 1} / ${state.stageCount} 단계 · ${state.stageTitle}", color = secondary, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag("routive_stage_label"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (0 until state.stageCount).forEach { i ->
            Box(Modifier.weight(1f).height(4.dp).background(if (i <= state.stageIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape))
        }
    }
    if (state.autoPaused && state.paused) Move60Card(Modifier.testTag("routive_auto_paused")) {
        Text("자동으로 일시정지했어요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("앱이나 알림 서비스가 멈춰서 확인할 수 없는 시간은 운동 시간에 넣지 않았어요. 준비되면 재개해 주세요.", color = secondary, style = MaterialTheme.typography.bodySmall)
    }
    Move60Card(Modifier.testTag("routive_stage_card")) {
        Text(state.stageTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(state.routineName, color = secondary, style = MaterialTheme.typography.bodySmall)
        Text("이 단계 경과", color = secondary, style = MaterialTheme.typography.bodySmall)
        Text(formatMmSs(state.elapsedSeconds), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("routive_elapsed"))
        Text(state.plannedLabel, color = secondary, modifier = Modifier.testTag("routive_planned"))
        val remaining = state.remainingSeconds
        when {
            remaining == null -> Text("남은 시간 미정", color = secondary, modifier = Modifier.testTag("routive_remaining_unknown"))
            state.overtimeSeconds > 0 -> Text("계획보다 ${formatMmSs(state.overtimeSeconds)} 더 진행 중", color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("routive_overtime"))
            else -> Text("남은 시간 ${formatMmSs(remaining)}", modifier = Modifier.testTag("routive_remaining"))
        }
        Text("♥ ${state.heartText}", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("routive_heart"))
        readinessHint(state.readiness, state.isLast)?.let {
            Text(it, color = secondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("routive_hint"))
        }
    }

    if (state.stageKind == StageKind.STRENGTH) state.rest?.let { RestCard(it, state.running, vm) }
    if (state.stageKind == StageKind.STRENGTH) state.exercises.forEach { StrengthExercise(it, vm, state.setError) }
    else state.exercises.forEach { e -> StageExercise(e, vm) }
    if (state.stageKind == StageKind.STRENGTH)
        Text("완료한 세트만 운동 기록에 반영돼요.", color = secondary, style = MaterialTheme.typography.bodySmall)

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = vm::back, enabled = state.stageIndex > 0, modifier = Modifier.heightIn(min = 48.dp).weight(1f).testTag("routive_back_stage")) { Text("이전 단계") }
        if (!state.isLast) TextButton(onClick = vm::skip, modifier = Modifier.heightIn(min = 48.dp).weight(1f).testTag("routive_skip")) { Text("이 단계 건너뛰기") }
        else TextButton(onClick = onSkipLast, modifier = Modifier.heightIn(min = 48.dp).weight(1f).testTag("routive_skip_last")) { Text("마무리 생략") }
    }
    state.nextStageTitle?.let {
        Text("다음 단계", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Move60Card(Modifier.testTag("routive_next_card")) { Text(it) }
    }
}

private fun readinessHint(r: StageReadiness, isLast: Boolean): String? {
    val go = if (isLast) "직접 운동을 완료하세요" else "직접 다음 단계로 넘어가세요"
    return when (r) {
        StageReadiness.PLAN_REACHED -> "계획한 시간이 됐어요. 준비되면 $go."
        StageReadiness.SETS_DONE -> "기록한 세트가 있어요. 준비되면 $go."
        StageReadiness.MANUAL -> "시간이 정해지지 않은 단계예요. 준비되면 $go."
        else -> null
    }
}

/** A non-strength exercise card; a cardio machine also lets the user save the values on its console (docs/v71, phone only). */
@Composable
private fun StageExercise(e: RoutiveExerciseUi, vm: RoutiveSessionViewModel) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    var sheet by rememberSaveable(e.id) { mutableStateOf(false) }
    var introSeen by rememberSaveable(e.id) { mutableStateOf(false) }
    var introForThisOpen by rememberSaveable(e.id) { mutableStateOf(false) }
    Move60Card(Modifier.testTag("routive_exercise_${e.id}")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(e.plannedLabel, color = secondary)
        }
        e.cardio?.let { c ->
            if (c.entries.isEmpty()) Text("기구 수치는 입력한 만큼만 기록돼요. 입력하지 않은 구간은 미기록으로 남아요.", color = secondary,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("routive_cardio_hint_${e.id}"))
            c.entries.forEach {
                Text("${formatMmSs(it.atStageSeconds.toLong())} 시점 · ${it.text}", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("routive_cardio_entry_${e.id}_${it.inputIndex}"))
            }
            Move60Button(onClick = {
                introForThisOpen = !introSeen && c.entries.isEmpty()
                introSeen = true
                sheet = true
            }, primary = false, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_input_${e.id}")) { Text("기구 수치 입력") }
            if (sheet) CardioInputSheet(e, c, vm, showIntro = introForThisOpen, onClose = { sheet = false })
        }
    }
}

/**
 * P06 Figma 05-B0/B1/B2/B3: first unrecorded / unverified model / direct input / invalid text.
 * No model-derived limits or fake zeroes. The actual save remains the existing domain operation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardioInputSheet(
    e: RoutiveExerciseUi,
    c: RoutiveCardioUi,
    vm: RoutiveSessionViewModel,
    showIntro: Boolean,
    onClose: () -> Unit
) {
    var page by rememberSaveable(e.id) { mutableStateOf(if (showIntro) "intro" else "input") }
    var values by rememberSaveable(e.id) { mutableStateOf(c.metrics.associate { it.key to "" }) }
    var saveError by rememberSaveable(e.id) { mutableStateOf<String?>(null) }

    fun discardDraft() {
        values = c.metrics.associate { it.key to "" }
        saveError = null
        onClose()
    }

    val hasValue = c.metrics.any { values[it.key].orEmpty().isNotBlank() }
    val hasInvalid = c.metrics.any { m ->
        val typed = values[m.key].orEmpty()
        typed.isNotBlank() && CardioMetrics.parseWithin(typed, c.equipmentKey, m) == null
    }
    val validToSave = hasValue && !hasInvalid

    ModalBottomSheet(
        onDismissRequest = { discardDraft() },
        modifier = Modifier.testTag("routive_cardio_sheet_${e.id}")
    ) {
        // Keep Save/Cancel visible above the IME. Only the form fields scroll.
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            when (page) {
                "intro" -> {
                    Text("기구 수치 기록", style = MaterialTheme.typography.titleLarge)
                    Text("아직 기록한 기구 수치가 없어요.", style = MaterialTheme.typography.bodyMedium)
                    Text("입력하지 않은 수치는 0으로 저장되지 않아요.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Move60Button(
                        onClick = { page = "input" }, primary = true,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_begin_${e.id}")
                    ) { Text("확인한 수치 입력하기") }
                    Move60Button(
                        onClick = { page = "unknown" }, primary = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_unknown_${e.id}")
                    ) { Text("기구 모델을 모르겠어요") }
                    Move60Button(
                        onClick = { discardDraft() }, primary = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_skip_${e.id}")
                    ) { Text("기록 없이 계속") }
                }
                "unknown" -> {
                    Text("기구 모델 미확인", style = MaterialTheme.typography.titleLarge)
                    Text("콘솔에 표시된 항목과 단위를 확인해 주세요.",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("확인하지 않은 값은 입력하거나 추정하지 않아도 돼요.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Move60Button(
                        onClick = { page = "input" }, primary = true,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_unknown_continue_${e.id}")
                    ) { Text("콘솔 확인 후 입력") }
                    Move60Button(
                        onClick = { discardDraft() }, primary = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routive_cardio_skip_${e.id}")
                    ) { Text("기록 없이 계속") }
                }
                else -> {
                    Text("${e.name} 수치 입력", style = MaterialTheme.typography.titleLarge)
                    Text("콘솔에서 확인한 숫자만 입력해 주세요. 입력하지 않은 항목은 미기록으로 남아요.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    c.metrics.forEach { m ->
                        OutlinedTextField(
                            value = values[m.key].orEmpty(),
                            onValueChange = { typed ->
                                // Preserve the raw value: '12a' must never silently become 12.
                                values = values + (m.key to typed)
                                saveError = null
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = { Text(m.label) },
                            isError = values[m.key].orEmpty().let {
                                it.isNotBlank() && CardioMetrics.parseWithin(it, c.equipmentKey, m) == null
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .testTag("routive_cardio_field_${e.id}_${m.key}")
                        )
                    }
                    val visibleError = if (hasInvalid) "숫자 형식이 올바르지 않습니다." else saveError
                    visibleError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("routive_cardio_error_${e.id}"))
                    }
                }
            }
            }
            if (page == "input") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Move60Button(
                        onClick = { discardDraft() }, primary = false,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("routive_cardio_cancel_${e.id}")
                    ) { Text("취소") }
                    Move60Button(
                        onClick = {
                            val typed = c.metrics.associateWith { values[it.key].orEmpty() }
                            when (val result = vm.saveCardioInput(e.name, typed)) {
                                is CardioSaveResult.Saved -> discardDraft()
                                is CardioSaveResult.Rejected -> saveError = when (result.reason) {
                                    CardioSaveResult.Reason.NO_VALUE -> "저장하려면 값을 하나 이상 입력해 주세요."
                                    CardioSaveResult.Reason.INVALID_VALUE -> "0 이상의 올바른 숫자를 입력해 주세요."
                                    CardioSaveResult.Reason.NOT_CARDIO_STAGE -> "유산소 단계에서만 입력할 수 있어요."
                                    else -> "저장하지 못했어요. 다시 시도해 주세요."
                                }
                            }
                        },
                        primary = true, enabled = validToSave,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("routive_cardio_save_${e.id}")
                    ) { Text("기록") }
                }
            }
        }
    }
}

@Composable
private fun StrengthExercise(e: RoutiveExerciseUi, vm: RoutiveSessionViewModel, setError: RoutiveSetError?) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Move60Card(Modifier.testTag("routive_exercise_${e.id}")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(e.targetSets?.let { "${e.done.size} / $it 세트" } ?: "${e.done.size}세트 완료", color = secondary, modifier = Modifier.testTag("routive_sets_${e.id}"))
        }
        e.done.forEach { Text("${it.number}세트 · ${it.kg}kg × ${it.reps}회", style = MaterialTheme.typography.bodyMedium) }
        var kg by remember(e.id, e.nextSetNumber) { mutableStateOf("") }
        var reps by remember(e.id, e.nextSetNumber) { mutableStateOf("") }
        Text(buildString {
            append("${e.nextSetNumber}세트")
            e.targetReps?.let { append(" · 목표 ${it}회") }
            e.restSeconds?.let { append(" · 휴식 ${formatMmSs(it)}") }
        }, color = secondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("routive_target_${e.id}"))
        val error = setError?.takeIf { it.exerciseId == e.id }?.error
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(kg, { kg = it.filter { c -> c.isDigit() || c == '.' }.take(5); vm.clearSetError() }, singleLine = true, label = { Text("kg") },
                isError = error == com.move60.workout.domain.SetInputError.WEIGHT,
                modifier = Modifier.weight(1f).testTag("routive_kg_${e.id}"))
            OutlinedTextField(reps, { reps = it.filter(Char::isDigit).take(3); vm.clearSetError() }, singleLine = true, label = { Text("회") },
                isError = error == com.move60.workout.domain.SetInputError.REPS,
                modifier = Modifier.weight(1f).testTag("routive_reps_${e.id}"))
        }
        if (error != null) Text(
            when (error) {
                com.move60.workout.domain.SetInputError.WEIGHT -> "무게는 0~${com.move60.workout.domain.SetLimits.MAX_KG.toInt()}kg 사이의 숫자로 입력해 주세요."
                com.move60.workout.domain.SetInputError.REPS -> "횟수는 ${com.move60.workout.domain.SetLimits.MIN_REPS}~${com.move60.workout.domain.SetLimits.MAX_REPS}회 사이의 정수로 입력해 주세요."
                com.move60.workout.domain.SetInputError.NOT_STORED -> "세트를 저장하지 못했어요. 다시 시도해 주세요."
            },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("routive_set_error_${e.id}")
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (e.done.isNotEmpty()) Move60Button(onClick = { vm.undoLastSet(e.id) }, primary = false,
                modifier = Modifier.weight(1f).testTag("routive_set_undo_${e.id}")) { Text("마지막 세트 취소") }
            Move60Button(onClick = { vm.completeSet(e.id, kg, reps) }, enabled = kg.isNotBlank() && reps.isNotBlank(),
                modifier = Modifier.weight(1f).testTag("routive_set_done_${e.id}")) { Text("세트 완료") }
        }
    }
}

@Composable
private fun RestCard(rest: RoutiveRestUi, running: Boolean, vm: RoutiveSessionViewModel) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Move60Card(Modifier.testTag("routive_rest_card")) {
        Text(if (rest.done) "휴식 끝" else "휴식 중", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("routive_rest_title"))
        if (rest.done) Text("준비되면 다음 세트를 시작하세요. 이후 시간은 다시 운동 시간에 포함돼요.", color = secondary, style = MaterialTheme.typography.bodySmall)
        else {
            Text(formatMmSs(rest.remainingSeconds), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("routive_rest_remaining"))
            Text(if (running) "휴식 시간은 운동 시간에 포함되지 않아요." else "일시정지 중에는 휴식 타이머도 멈춰 있어요.", color = secondary, style = MaterialTheme.typography.bodySmall)
        }
        Move60Button(onClick = vm::skipRest, primary = false, modifier = Modifier.fillMaxWidth().testTag("routive_rest_skip")) { Text(if (rest.done) "닫기" else "휴식 건너뛰기") }
    }
}
