package com.rohanNarayan.omnicrosswords.ui.crosswordscreen

import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_SEND
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Support
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rohanNarayan.omnicrosswords.data.Crossword
import com.rohanNarayan.omnicrosswords.data.CrosswordDataViewModel
import com.rohanNarayan.omnicrosswords.ui.settings.SettingsViewModel
import com.rohanNarayan.omnicrosswords.ui.utils.getClueId
import com.rohanNarayan.omnicrosswords.ui.utils.getNextClueID
import com.rohanNarayan.omnicrosswords.ui.utils.getNextTag
import com.rohanNarayan.omnicrosswords.ui.utils.getNextTagAndCheck
import com.rohanNarayan.omnicrosswords.ui.utils.getPreviousClueID
import com.rohanNarayan.omnicrosswords.ui.utils.getPreviousTag
import com.rohanNarayan.omnicrosswords.ui.utils.getProgress
import com.rohanNarayan.omnicrosswords.ui.utils.isGoingAcross
import com.rohanNarayan.omnicrosswords.ui.utils.toSmallFormattedDate
import com.rohanNarayan.omnicrosswords.ui.utils.toTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CrosswordViewModel(
    crossword: Crossword,
    dataVm: CrosswordDataViewModel,
    settingsVm: SettingsViewModel
) : ViewModel() {
    private var _crossword: Crossword = crossword
    private var _dataVm: CrosswordDataViewModel = dataVm
    private var _settingsVm: SettingsViewModel = settingsVm
    private val _uiState = MutableStateFlow(CrosswordUiState())
    val uiState: StateFlow<CrosswordUiState> = _uiState.asStateFlow()

    init {
        _uiState.update {
            it.copy(
                entry = _crossword.entry,
                helpTracking = _crossword.helpTracking.ifEmpty { null },
                errorTrackingEnabled = _settingsVm.settings.value.defaultErrorTracking,
                isSolved = _crossword.isSolved,
                elapsedSeconds = _crossword.elapsedTime
            )
        }
    }

    private var timerJob: Job? = null

    fun getClueId(): String? {
        val currentState = _uiState.value
        val clueId: String? = getClueId(
            tag = currentState.focusedTag, goingAcross = currentState.goingAcross,
            tagToClueMap = _crossword.tagToClueMap
        )
        return clueId
    }

    fun getActiveClue(): String? {
        return _crossword.clues[getClueId()]
    }

    //region Changing Focus Basics

    /*
     If they tapped on the focused cell, toggle the direction. If not, change focus to that cell
     */
    fun onCellTap(tag: Int) {
        val currentState = _uiState.value
        if (_crossword.symbols[tag] != -1) {
            if (currentState.focusedTag == tag) {
                toggleDirection()
            } else {
                changeFocus(tag)
            }
        }
    }

    /*
     Change focus to specified tag. If goingAcross is specified, change it. If not, leave it alone
     */
    fun changeFocus(tag: Int, goingAcross: Boolean? = null) {
        if (tag < 0 || tag >= _crossword.symbols.size || (_crossword.tagToClueMap[tag].isEmpty())) {
            return
        }
        val currentState = _uiState.value

        if (currentState.focusedTag == -1) {
            maybeStartTimer()
        }

        var newGoingAcross = goingAcross ?: currentState.goingAcross
        val currentDirection = if (currentState.goingAcross) "D" else "A"
        if (_crossword.tagToClueMap[tag][currentDirection]?.isEmpty() ?: true) {
            // if we're going across and across clue doesn't exist, switch to going down
            newGoingAcross = !newGoingAcross
        }
        _uiState.update {
            it.copy(focusedTag = tag, goingAcross = newGoingAcross, isRebusModeEnabled = false)
        }
        setHighlighting()
    }

    /*
     Reset highlighting based on current tag and goingAcross
     */
    fun setHighlighting() {
        val currentState = _uiState.value
        val clueId: String? = getClueId(
            tag = currentState.focusedTag, goingAcross = currentState.goingAcross,
            tagToClueMap = _crossword.tagToClueMap
        )
        val tagsForClue: List<Int>? = _crossword.clueToTagsMap[clueId]
        _uiState.update {
            it.copy(highlighted = tagsForClue?.toSet() ?: emptySet())
        }
    }

    //endregion

    //region Crossword Setting Toggles

    fun toggleErrorTracking() {
        val currentState = _uiState.value

        if (!currentState.errorTrackingEnabled) {
            // we're going to turn it on, so check help tracking
            val newHelpTracking = currentState.helpTracking?.toMutableList()
            if (newHelpTracking != null) {
                for (tag in 0..<_crossword.symbols.size) {
                    if (!currentState.entry[tag].isEmpty()
                        && currentState.entry[tag] != _crossword.solution[tag]
                    ) {
                        newHelpTracking[tag] = true
                    }
                }
                saveEntry(currentState.entry, newHelpTracking)
            }
        }

        _uiState.update {
            it.copy(errorTrackingEnabled = !currentState.errorTrackingEnabled)
        }
    }

    fun toggleRebusMode(newValue: Boolean? = null) {
        val currentState = _uiState.value
        _uiState.update {
            it.copy(isRebusModeEnabled = newValue ?: !currentState.isRebusModeEnabled)
        }
    }

    fun toggleShowKeyboard() {
        val currentState = _uiState.value
        _uiState.update {
            it.copy(showKeyboard = !currentState.showKeyboard)
        }
    }

    //endregion

    //region crossword clue toolbar actions
    fun solveCell() {
        val currentState = _uiState.value
        val focusedTag = currentState.focusedTag

        val newEntry = currentState.entry.toMutableList()
        val newHelpTracking = currentState.helpTracking?.toMutableList()
        newEntry[focusedTag] = _crossword.solution[focusedTag]
        if (newHelpTracking != null) {
            newHelpTracking[focusedTag] = true
        }

        goToNextTagAndCheck()
        saveEntry(newEntry, newHelpTracking)
    }

    fun toggleDirection() {
        val currentState = _uiState.value
        val newDirection = if (currentState.goingAcross) "D" else "A"

        if (_crossword.tagToClueMap[currentState.focusedTag][newDirection]?.isEmpty() ?: true) {
            // if we're going to try to go to across and across clue doesn't exist, do nothing
            return
        }
        _uiState.update {
            it.copy(goingAcross = !it.goingAcross)
        }
        setHighlighting()
    }

    fun goToPreviousClue() {
        val currentState = _uiState.value

        val currentTag = currentState.focusedTag
        val previousClueId = getPreviousClueID(
            tag = currentTag, goingAcross = currentState.goingAcross,
            clues = _crossword.clues, tagToClueMap = _crossword.tagToClueMap
        )
        val newGoingAcross = isGoingAcross(previousClueId)
        _uiState.update {
            it.copy(goingAcross = newGoingAcross)
        }
        val previousClueStartTag: Int = _crossword.clueToTagsMap[previousClueId]!!.min()
        val nextTagAndDirection = getNextTagAndCheck(
            startTag = previousClueStartTag,
            currentTag = currentTag,
            goingAcross = newGoingAcross,
            checkCluesForwards = false,
            crosswordEntry = currentState.entry,
            tagToClueMap = _crossword.tagToClueMap,
            clueToTagsMap = _crossword.clueToTagsMap,
            clues = _crossword.clues,
            crosswordWidth = _crossword.width.toInt(),
            settings = _settingsVm.settings.value
        )
        changeFocus(tag = nextTagAndDirection.tag, goingAcross = nextTagAndDirection.goingAcross)
    }

    fun goToNextClue() {
        val currentState = _uiState.value

        val currentTag = currentState.focusedTag
        val nextClueId = getNextClueID(
            tag = currentTag, goingAcross = currentState.goingAcross,
            clues = _crossword.clues, tagToClueMap = _crossword.tagToClueMap
        )
        val newGoingAcross = isGoingAcross(nextClueId)
        _uiState.update {
            it.copy(goingAcross = newGoingAcross)
        }
        val nextClueStartTag: Int = _crossword.clueToTagsMap[nextClueId]!!.min()
        val nextTagAndDirection = getNextTagAndCheck(
            startTag = nextClueStartTag,
            currentTag = currentTag,
            goingAcross = newGoingAcross,
            checkCluesForwards = true,
            crosswordEntry = currentState.entry,
            tagToClueMap = _crossword.tagToClueMap,
            clueToTagsMap = _crossword.clueToTagsMap,
            clues = _crossword.clues,
            crosswordWidth = _crossword.width.toInt(),
            settings = _settingsVm.settings.value
        )
        changeFocus(tag = nextTagAndDirection.tag, goingAcross = nextTagAndDirection.goingAcross)
    }
    //endregion

    //region Crossword Toolbar Buttons
    fun isClueTappable(): Boolean {
        return _settingsVm.settings.value.clueTapAction != 0
    }

    fun onClueTap() {
        return when (_settingsVm.settings.value.clueTapAction) {
            1 -> {
                toggleDirection()
            }

            2 -> {
                goToNextClue()
            }

            else -> {}
        }
    }

    fun getButtons(): List<CrosswordClueToolbarButtonData> {
        return listOf(
            getFirstButton(),
            getSecondButton(),
            getThirdButton(),
            getFourthButton()
        )
    }

    private val toolbarButtonMap: Map<CrosswordClueToolbarButton, CrosswordClueToolbarButtonData> =
        mapOf(
            CrosswordClueToolbarButton.TOGGLE to CrosswordClueToolbarButtonData(
                image = Icons.AutoMirrored.Filled.RotateLeft,
                description = "Toggle Direction",
                action = { toggleDirection() }
            ),
            CrosswordClueToolbarButton.SOLVE to CrosswordClueToolbarButtonData(
                image = Icons.Default.Support,
                description = "Solve Cell",
                action = { solveCell() }
            ),
            CrosswordClueToolbarButton.PREVIOUS to CrosswordClueToolbarButtonData(
                image = Icons.Default.ChevronLeft,
                description = "Previous Clue",
                action = { goToPreviousClue() }
            ),
            CrosswordClueToolbarButton.NEXT to CrosswordClueToolbarButtonData(
                image = Icons.Default.ChevronRight,
                description = "Next Clue",
                action = { goToNextClue() }
            ),
        )

    private fun getFirstButton(): CrosswordClueToolbarButtonData {
        return when (_settingsVm.settings.value.clueControlPlacement) {
            1, 2 -> toolbarButtonMap[CrosswordClueToolbarButton.PREVIOUS]!! // split or left
            else -> toolbarButtonMap[CrosswordClueToolbarButton.TOGGLE]!! // right
        }
    }

    private fun getSecondButton(): CrosswordClueToolbarButtonData {
        return when (_settingsVm.settings.value.clueControlPlacement) {
            2 -> toolbarButtonMap[CrosswordClueToolbarButton.NEXT]!! // left
            else -> toolbarButtonMap[CrosswordClueToolbarButton.SOLVE]!! // split or right
        }
    }

    private fun getThirdButton(): CrosswordClueToolbarButtonData {
        return when (_settingsVm.settings.value.clueControlPlacement) {
            1, 2 -> toolbarButtonMap[CrosswordClueToolbarButton.TOGGLE]!! // split or left
            else -> toolbarButtonMap[CrosswordClueToolbarButton.PREVIOUS]!! // right
        }
    }

    private fun getFourthButton(): CrosswordClueToolbarButtonData {
        return when (_settingsVm.settings.value.clueControlPlacement) {
            2 -> toolbarButtonMap[CrosswordClueToolbarButton.SOLVE]!! // left
            else -> toolbarButtonMap[CrosswordClueToolbarButton.NEXT]!! // split or right
        }
    }
    //endregion

    //region Text Field manipulation
    fun onInputReceived(char: Char, fromVirtualKeyboard: Boolean) {
        if (!fromVirtualKeyboard) {
            _uiState.update { it.copy(showKeyboard = false) }
        }

        val currentState = _uiState.value
        val focusedTag = currentState.focusedTag

        if (char == '.' || currentState.isSolved || focusedTag == -1
            || focusedTag > _crossword.entry.size
        ) {
            return
        }

        if (char == ' ') {
            if (_settingsVm.settings.value.spaceTogglesDirection) {
                toggleDirection()
            } else {
                goToNextTagAndCheck()
            }
            return
        }
        val newEntry = currentState.entry.toMutableList()
        val newHelpTracking = currentState.helpTracking?.toMutableList()
        if (currentState.isRebusModeEnabled) {
            newEntry[focusedTag] += char.uppercase()
        } else {
            newEntry[focusedTag] = char.uppercase()
            if (newHelpTracking != null
                && currentState.errorTrackingEnabled
                && _crossword.solution[focusedTag] != char.uppercase()
            ) {
                newHelpTracking[focusedTag] = true
            }
            goToNextTagAndCheck()
        }
        saveEntry(newEntry, newHelpTracking)
    }

    fun onBackspace() {
        val currentState = _uiState.value
        if (currentState.entry[currentState.focusedTag].isNotEmpty()) {
            val newEntry = currentState.entry.toMutableList()
            newEntry[currentState.focusedTag] = ""
            saveEntry(newEntry)
        } else {
            val previousTag: Int = getPreviousTag(
                tag = currentState.focusedTag,
                goingAcross = currentState.goingAcross, crosswordLength = _crossword.width.toInt()
            )

            if (previousTag >= 0 && previousTag < _crossword.symbols.count() &&
                _crossword.symbols[previousTag] != -1
            ) {
                // previous tag is valid, so clear it and go there
                val newEntry = currentState.entry.toMutableList()
                newEntry[previousTag] = ""
                saveEntry(newEntry)
                changeFocus(previousTag)
            } else {
                // just go somewhere
                for (potentialTag in (0 until previousTag).reversed()) {
                    if (_crossword.symbols[potentialTag] != -1) {
                        changeFocus(potentialTag)
                    }
                }
            }
        }
    }
    //endregion

    //region Share Text
    fun shareIntent(context: Context) {
        val sendIntent: Intent = Intent().apply {
            action = ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, getShareText())
            type = "text/plain"
        }

        val shareIntent = Intent.createChooser(sendIntent, null)
        context.startActivity(shareIntent)
    }

    fun getShareText(): String {
        val shareTextList = ArrayList<String>()
        val title = _crossword.outletName + " " + toSmallFormattedDate(_crossword.date)
        shareTextList.add("🧩 $title")

        if (!_uiState.value.isSolved) {
            val progressBarSize = 6
            val emptyBar = "░".repeat(progressBarSize)
            val progress = getProgress(_crossword.symbols, _uiState.value.entry)
            val filledSize = (progressBarSize * progress).toInt()
            val filledInBar = "█".repeat(filledSize)
            val progressBar = emptyBar.replaceRange(0, filledSize, filledInBar)

            shareTextList.add("⏳ Progress: [$progressBar]")
        }

        if (_uiState.value.elapsedSeconds > 0) {
            val timePrefix: String = if (_uiState.value.isSolved) "⏱️ Solve Time: " else "⏱️ Time: "
            shareTextList.add(timePrefix + toTime(_uiState.value.elapsedSeconds))
        }

        shareTextList.add("🔲 Omni Crosswords")
        return shareTextList.joinToString("\n")
    }
    //endregion

    fun goToNextTagAndCheck() {
        val currentState = _uiState.value
        val width = _crossword.width.toInt()
        val goingAcross = currentState.goingAcross
        val nextTag = getNextTag(
            tag = currentState.focusedTag, goingAcross = goingAcross,
            crosswordLength = width
        )
        val nextTagAndDirection = getNextTagAndCheck(
            startTag = nextTag,
            currentTag = currentState.focusedTag,
            goingAcross = goingAcross,
            checkCluesForwards = true,
            crosswordEntry = currentState.entry,
            tagToClueMap = _crossword.tagToClueMap,
            clueToTagsMap = _crossword.clueToTagsMap,
            clues = _crossword.clues,
            crosswordWidth = width,
            settings = _settingsVm.settings.value
        )
        changeFocus(tag = nextTagAndDirection.tag, goingAcross = nextTagAndDirection.goingAcross)
    }

    fun saveEntry(newEntry: List<String>) {
        saveEntry(newEntry, _uiState.value.helpTracking)
    }

    fun saveEntry(newEntry: List<String>, newHelpTracking: List<Boolean>?) {
        val isSolved: Boolean = newEntry == _crossword.solution
        _uiState.update {
            it.copy(
                entry = newEntry,
                isSolved = isSolved,
                helpTracking = newHelpTracking
            )
        }
        val currentTime = _uiState.value.elapsedSeconds
        val newCrossword: Crossword = _crossword.copy(
            entry = newEntry,
            isSolved = isSolved,
            elapsedTime = currentTime,
            helpTracking = newHelpTracking ?: emptyList()
        )
        viewModelScope.launch {
            _dataVm.localInsert(
                crossword = newCrossword
            )
        }
    }


    //region Timer Utilities
    private fun maybeStartTimer() {
        timerJob?.cancel()
        if (!_settingsVm.settings.value.showTimer || _uiState.value.isSolved) {
            return
        }
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                if (_uiState.value.isSolved) {
                    stopTimer()
                }
                val newTime = _uiState.value.elapsedSeconds + 1
                _uiState.update { it.copy(elapsedSeconds = newTime) }
            }
        }
    }

    fun stopTimer() {
        timerJob?.cancel()
    }

    fun getTimerValue(): String {
        if (_crossword.isSolved) {
            return toTime(_crossword.elapsedTime)
        }
        return toTime(_uiState.value.elapsedSeconds)
    }
    //endregion
}
