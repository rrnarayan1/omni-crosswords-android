package com.rohanNarayan.omnicrosswords.ui.listscreen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.rohanNarayan.omnicrosswords.data.Crossword
import com.rohanNarayan.omnicrosswords.data.CrosswordDataViewModel
import com.rohanNarayan.omnicrosswords.ui.nav.NavRoute
import com.rohanNarayan.omnicrosswords.ui.settings.SettingsViewModel
import com.rohanNarayan.omnicrosswords.ui.utils.horizontalPadding
import com.rohanNarayan.omnicrosswords.ui.utils.smallHorizontalPadding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrosswordListScreen(
    navController: NavController,
    settingsVm: SettingsViewModel,
    dataViewModel: CrosswordDataViewModel
) {
    val settings = settingsVm.settings.collectAsState()
    var isRefreshing by remember { mutableStateOf(true) }
    val refreshScope = rememberCoroutineScope()
    val crosswordListFlow =
        dataViewModel.localGetAllRecords(showSolved = settings.value.showSolvedPuzzles)
    val hiddenCrosswordListFlow = dataViewModel.localGetAllRecords(
        showSolved = settings.value.showSolvedPuzzles,
        showOnlyHidden = true
    )
    val crosswordList = crosswordListFlow.collectAsState(initial = emptyList())
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        fetchCrosswords(
            vm = dataViewModel,
            settingsVm = settingsVm,
            existingCrosswords = crosswordListFlow,
            hiddenCrosswords = hiddenCrosswordListFlow,
            onComplete = { isRefreshing = false }
        )
    }

    LaunchedEffect(crosswordList.value.firstOrNull()?.id, isRefreshing) {
        if (!isRefreshing && crosswordList.value.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crosswords", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { navController.navigate(route = NavRoute.Upload.route) }) {
                        Icon(imageVector = Icons.Default.FileUpload, contentDescription = "Upload")
                    }
                    IconButton(onClick = { navController.navigate(route = NavRoute.Settings.route) }) {
                        Icon(imageVector = Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                refreshScope.launch {
                    isRefreshing = true
                    fetchCrosswords(
                        vm = dataViewModel,
                        settingsVm = settingsVm,
                        existingCrosswords = crosswordListFlow,
                        hiddenCrosswords = hiddenCrosswordListFlow,
                        onComplete = { isRefreshing = false }
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = smallHorizontalPadding),
                state = listState
            ) {
                val isScrollInProgress = listState.isScrollInProgress
                items(crosswordList.value, key = { it.id }) { crossword ->
                    CrosswordListItem(
                        navController = navController,
                        isScrolling = { isScrollInProgress },
                        crossword = crossword,
                        settingsVm = settingsVm,
                        onDismiss = { dismissCrossword(dataViewModel, crossword) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = horizontalPadding),
                        thickness = 1.dp,
                        color = Color.LightGray
                    )
                }
            }
        }
    }
}

suspend fun fetchCrosswords(
    vm: CrosswordDataViewModel, settingsVm: SettingsViewModel,
    existingCrosswords: Flow<List<Crossword>>,
    hiddenCrosswords: Flow<List<Crossword>>,
    onComplete: () -> Unit
) {
    val maybeExistingCrosswords: List<Crossword>? = existingCrosswords.firstOrNull()
    val maybeHiddenCrosswords: List<Crossword>? = hiddenCrosswords.firstOrNull()
    val existingCrosswordsIds: Set<String> =
        maybeExistingCrosswords?.map { it.id }?.toSet() ?: emptySet()
    val maybeLatestDate: Long? = maybeExistingCrosswords?.firstOrNull()?.date

    val coldStartTime = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    coldStartTime.add(Calendar.DATE, -7)

    val subscribedOutlets = settingsVm.settings.value.subscribedOutlets
    val fetchAfter: Long = maybeLatestDate ?: coldStartTime.time.toInstant().epochSecond

    val remoteCrosswords: Flow<List<Crossword>> = vm.remoteQuery(fetchAfter, subscribedOutlets)
    remoteCrosswords.collect { remoteCrosswordList ->
        remoteCrosswordList.forEach { remoteCrossword ->
            if (!existingCrosswordsIds.contains(remoteCrossword.id)) {
                vm.localInsert(remoteCrossword)
            }
        }
        maybeDeleteCrosswords(
            vm = vm, settingsVm = settingsVm,
            existingCrosswords = maybeExistingCrosswords,
            hiddenCrosswords = maybeHiddenCrosswords
        )
        onComplete()
    }
}

fun maybeDeleteCrosswords(
    vm: CrosswordDataViewModel, settingsVm: SettingsViewModel,
    existingCrosswords: List<Crossword>?,
    hiddenCrosswords: List<Crossword>?
) {
    if (existingCrosswords == null) {
        return
    }
    val allCrosswords: List<Crossword> = existingCrosswords + hiddenCrosswords.orEmpty()
    val subscribedOutlets = settingsVm.settings.value.subscribedOutlets
    val deletionDays = settingsVm.settings.value.deletionDays
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    calendar.add(Calendar.DATE, -(deletionDays + 1))
    val deletionDate: Date? = if (deletionDays != -1) calendar.time else null

    allCrosswords.forEach {
        val crosswordDate = Date(it.date * 1000)
        if (deletionDate != null && deletionDate > crosswordDate) {
            vm.localDelete(it)
        } else if (!subscribedOutlets.contains(it.outletName) && !it.isCustom) {
            vm.localDelete(it)
        }

        // Commented out - this deletes the last N days of crosswords
//        val daysAgo = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
//        daysAgo.add(Calendar.DATE, -6)
//        if (crosswordDate > daysAgo.time) {
//            vm.localDelete(it)
//        }
    }
}

fun dismissCrossword(dataVm: CrosswordDataViewModel, crossword: Crossword) {
    dataVm.localInsert(
        crossword.copy(isHidden = true)
    )
}
