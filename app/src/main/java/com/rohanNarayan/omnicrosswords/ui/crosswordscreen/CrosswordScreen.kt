package com.rohanNarayan.omnicrosswords.ui.crosswordscreen

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rohanNarayan.omnicrosswords.data.Crossword
import com.rohanNarayan.omnicrosswords.data.CrosswordDataViewModel
import com.rohanNarayan.omnicrosswords.ui.settings.SettingsViewModel
import com.rohanNarayan.omnicrosswords.ui.utils.crosswordToolbarHeight
import com.rohanNarayan.omnicrosswords.ui.utils.horizontalPadding
import com.rohanNarayan.omnicrosswords.ui.utils.keyboardHeight
import com.rohanNarayan.omnicrosswords.ui.utils.maximumCellSize
import com.rohanNarayan.omnicrosswords.ui.utils.smallHorizontalPadding
import com.rohanNarayan.omnicrosswords.ui.utils.verticalPadding
import kotlin.math.min

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrosswordScreen(
    dataViewModel: CrosswordDataViewModel, settingsVm: SettingsViewModel,
    crosswordId: String?, goBack: () -> Unit
) {
    if (crosswordId == null) {
        return
    }
    val crosswordState = dataViewModel.localGet(crosswordId).collectAsState(initial = null)

    if (crosswordState.value != null) {
        val crossword = crosswordState.value!!
        val vm = viewModel {
            CrosswordViewModel(
                crossword = crossword,
                dataVm = dataViewModel,
                settingsVm = settingsVm
            )
        }
        val state by vm.uiState.collectAsState()
        val activeClue = remember(state) {
            vm.getActiveClue()
        }
        val settings = settingsVm.settings.collectAsState()
        val scrollState = rememberScrollState()
        val focusRequester = remember { FocusRequester() }
        var topBarHeightPx by remember { mutableIntStateOf(0) }

        val context = LocalContext.current
        val density = LocalDensity.current
        val widthDp: Float = with(density) {
            LocalWindowInfo.current.containerSize.width.toDp().value
        }

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }

        val maxWidth = maximumCellSize.value
        var boxWidthDp = (widthDp - smallHorizontalPadding.value * 2) / crossword.width
        boxWidthDp = min(maxWidth, boxWidthDp)

        BoxWithConstraints {
            val totalScreenHeightDp = maxHeight

            Scaffold(
                topBar = {
                    CrosswordTopBar(
                        crossword = crossword,
                        isSolved = state.isSolved,
                        isErrorTrackingEnabled = state.errorTrackingEnabled,
                        onErrorTrackingChange = { vm.toggleErrorTracking() },
                        isRebusModeEnabled = state.isRebusModeEnabled,
                        onRebusModeChange = { vm.toggleRebusMode() },
                        goBack = goBack,
                        showKeyboard = state.showKeyboard,
                        shareIntent = { vm.shareIntent(context) },
                        onShowKeyboardChange = { vm.toggleShowKeyboard() },
                        setTopBarHeight = { height ->
                            topBarHeightPx = height
                        }
                    )
                },
                bottomBar = {
                    val topBarHeightDp = with(density) { topBarHeightPx.toDp() }

                    CrosswordScaffoldBottomBar(
                        vm = vm,
                        isVisible = state.focusedTag != -1,
                        showKeyboard = state.showKeyboard,
                        boxWidthDp = boxWidthDp,
                        crossword = crossword,
                        activeClue = activeClue,
                        clueFontSize = settings.value.clueFontSize,
                        totalScreenHeightDp = totalScreenHeightDp - topBarHeightDp
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester)
                        .focusable()
                        .onKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                if (keyEvent.key == Key.Backspace) {
                                    vm.onBackspace()
                                    true
                                } else {
                                    val char = keyEvent.utf16CodePoint.toChar()
                                    if (!char.isLetter()) {
                                        false
                                    } else {
                                        vm.onInputReceived(char, false)
                                        true
                                    }
                                }
                            } else {
                                false
                            }
                        }) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = verticalPadding)
                        ) {
                            Column(modifier = Modifier.align(Alignment.Center)) {
                                for (row in 0 until crossword.height) {
                                    Row {
                                        for (column in 0 until crossword.width) {
                                            val tag = (row * crossword.width + column).toInt()
                                            val letter = state.entry.getOrElse(tag) { "" }
                                            val isHighlighted = state.highlighted.contains(tag)
                                            val isExtraHighlighted =
                                                crossword.clueToExtraHighlightMap[vm.getClueId()]?.contains(tag)
                                            val showHelpReceived: Boolean =
                                                if (settings.value.showHelpIndicators)
                                                    state.helpTracking?.getOrElse(tag) { false }
                                                        ?: false
                                                else false
                                            CrosswordCell(
                                                value = letter,
                                                correctValue = crossword.solution[tag],
                                                errorTrackingEnabled = state.errorTrackingEnabled,
                                                showHelpReceived = showHelpReceived,
                                                symbol = crossword.symbols[tag],
                                                isFocusedTag = (tag == state.focusedTag),
                                                isHighlighted = isHighlighted,
                                                isExtraHighlighted = isExtraHighlighted ?: false,
                                                boxWidthDp = boxWidthDp,
                                                onClick = { vm.onCellTap(tag) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (state.focusedTag != -1) {
                            if (settings.value.showTimer) {
                                Text(
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .padding(horizontal = horizontalPadding),
                                    text = vm.getTimerValue()
                                )
                            }

                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CrosswordScaffoldBottomBar(
    vm: CrosswordViewModel, isVisible: Boolean, showKeyboard: Boolean,
    boxWidthDp: Float, crossword: Crossword, activeClue: String?,
    clueFontSize: Int, totalScreenHeightDp: Dp
) {
    var heightOfElements = (crossword.height * boxWidthDp)
    if (showKeyboard) {
        heightOfElements += keyboardHeight.value
    }
    // see if we have space for timer, actions and clue
    heightOfElements += crosswordToolbarHeight.value * 3
    val extraDisplaySpace = totalScreenHeightDp.value - heightOfElements

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = verticalPadding), // Accommodate the system bar
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isVisible) {
            CrosswordClueToolbar(
                vm = vm,
                width = boxWidthDp * crossword.width,
                extraDisplaySpace = extraDisplaySpace,
                activeClue = activeClue,
                clueFontSize = clueFontSize,
            )
        }

        if (showKeyboard) {
            AnimatedVisibility(
                visible = isVisible,
                enter = slideInVertically(initialOffsetY = { it }), // Slide up from bottom
                exit = slideOutVertically(targetOffsetY = { it })   // Slide down out of view
            ) {
                CompactCrosswordKeyboard(
                    onKeyClick = { vm.onInputReceived(it, true) },
                    onDelete = { vm.onBackspace() }
                )
            }
        }
    }
}
