package org.bibletranslationtools.orature.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.all
import org.bibletranslationtools.orature.resources.bookDeleted
import org.bibletranslationtools.orature.resources.changeEdition
import org.bibletranslationtools.orature.resources.createProjectMessageBody
import org.bibletranslationtools.orature.resources.createProjectMessageTitle
import org.bibletranslationtools.orature.resources.deleteProject
import org.bibletranslationtools.orature.resources.exportFailed
import org.bibletranslationtools.orature.resources.exportSuccessful
import org.bibletranslationtools.orature.resources.filter
import org.bibletranslationtools.orature.resources.goBack
import org.bibletranslationtools.orature.resources.ic_import
import org.bibletranslationtools.orature.resources.`import`
import org.bibletranslationtools.orature.resources.languagePair
import org.bibletranslationtools.orature.resources.modifyContributors
import org.bibletranslationtools.orature.resources.newProject
import org.bibletranslationtools.orature.resources.newTestament
import org.bibletranslationtools.orature.resources.oldTestament
import org.bibletranslationtools.orature.resources.options
import org.bibletranslationtools.orature.resources.projectDeleted
import org.bibletranslationtools.orature.resources.projectTitle
import org.bibletranslationtools.orature.resources.projects
import org.bibletranslationtools.orature.resources.searchBooks
import org.bibletranslationtools.orature.resources.showLocation
import org.bibletranslationtools.orature.resources.undo
import org.bibletranslationtools.orature.resources.updateEdition
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.components.BookFilter
import org.bibletranslationtools.orature.ui.components.OratureBookFilterSheet
import org.bibletranslationtools.orature.ui.components.OratureBookList
import org.bibletranslationtools.orature.ui.components.OratureBookSheet
import org.bibletranslationtools.orature.ui.components.OratureEditionChangeDialog
import org.bibletranslationtools.orature.ui.components.OratureProjectGroupCard
import org.bibletranslationtools.orature.ui.components.OratureProjectInfoSheet
import org.bibletranslationtools.orature.ui.components.OratureProjectWizardSection
import org.bibletranslationtools.orature.ui.components.OratureSheet
import org.bibletranslationtools.orature.ui.components.OratureSheetAction
import org.bibletranslationtools.orature.ui.components.OratureSheetTitle
import org.bibletranslationtools.orature.ui.components.isCompactWidth
import org.bibletranslationtools.orature.ui.components.projectModeLabel
import org.bibletranslationtools.orature.ui.components.sections
import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureEditionChangeTarget
import org.bibletranslationtools.orature.ui.viewmodels.OratureHomeUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureHomeViewModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupKey
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupUiModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectWizardViewModel
import org.bibletranslationtools.orature.ui.viewmodels.WizardStep
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.bibletranslationtools.shared.ui.platform.PlatformBackHandler
import org.bibletranslationtools.shared.ui.platform.canOpenInFileManager
import org.bibletranslationtools.shared.ui.platform.openInFileManager
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Orature's home: the Projects list and the selected project's books (or the new-project wizard).
 * A wide window shows them side by side, like HomePage2's borderpane(left = projects, center =
 * BookSection); a phone-width one shows Projects first and opens the books over it.
 */
@Composable
fun OratureHomeScreen(
    viewModel: OratureHomeViewModel,
    wizardViewModel: OratureProjectWizardViewModel,
    onBookClick: (OratureBookUiModel) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val wizardState by wizardViewModel.uiState.collectAsState()

    // Center-pane mode: BOOK_TABLE by default; the new-project card swaps in the WIZARD.
    // On cancel/complete we swap back and the wizard VM's onComplete reloads projects.
    var centerMode by remember { mutableStateOf(CenterPaneMode.BOOK_TABLE) }
    // The project-import modal (JVM: ImportProjectDialog), opened from the home import button.
    var showImport by remember { mutableStateOf(false) }
    val compact = isCompactWidth()

    // When the wizard finishes creating (or matching) a project, close it, return to the
    // book table, and reselect the created group — mirrors Orature's onNavigateBack
    // (mainSection → bookFragment) + bookMarkedProjectGroupProperty selection.
    LaunchedEffect(wizardViewModel) {
        wizardViewModel.projectCreated.collect { created ->
            centerMode = CenterPaneMode.BOOK_TABLE
            viewModel.selectCreatedProject(created)
        }
    }

    OratureHomeContent(
        uiState = uiState,
        wizardState = wizardState,
        centerMode = centerMode,
        onSelectGroup = { key ->
            // Selecting a project group returns to the book table (JVM: exitWizard on group tap).
            if (centerMode == CenterPaneMode.WIZARD) {
                wizardViewModel.reset()
                centerMode = CenterPaneMode.BOOK_TABLE
            }
            viewModel.onSelectProjectGroup(key)
        },
        onBookSearchQueryChange = viewModel::onBookSearchQueryChange,
        onBookClick = { book ->
            viewModel.onBookClick(book)
            onBookClick(book)
        },
        onScheduleGroupDelete = viewModel::scheduleGroupDelete,
        onUndoGroupDelete = viewModel::undoGroupDelete,
        onDeleteBook = viewModel::deleteBook,
        onNewProjectClick = {
            viewModel.onNewProjectClick()
            wizardViewModel.reset()
            centerMode = CenterPaneMode.WIZARD
        },
        onImportClick = { showImport = true },
        onWizardModeSelected = wizardViewModel::onModeSelected,
        onWizardBack = {
            // Step-1 back cancels the wizard and returns to the book table.
            if (!wizardViewModel.onBack()) {
                wizardViewModel.reset()
                centerMode = CenterPaneMode.BOOK_TABLE
            }
        },
        onWizardLanguageSelected = wizardViewModel::onLanguageSelected,
        onWizardResourceVersionSelected = wizardViewModel::onResourceVersionSelected,
        onWizardEditionSelected = wizardViewModel::onEditionSelected,
        onWizardSourceSearchChange = wizardViewModel::onSourceLanguageSearchQueryChange,
        onWizardTargetSearchChange = wizardViewModel::onTargetLanguageSearchQueryChange,
        onEditionChanged = viewModel::onEditionChanged
    )

    if (showImport) {
        org.bibletranslationtools.orature.ui.components.OratureImportProjectDialog(
            onDismiss = { showImport = false },
            showDropArea = !compact
        )
    }
}

/** What occupies the home center region: the book table, or the project-creation wizard. */
enum class CenterPaneMode { BOOK_TABLE, WIZARD }

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun OratureHomeContent(
    uiState: OratureHomeUiState,
    wizardState: org.bibletranslationtools.orature.ui.viewmodels.WizardUiState,
    centerMode: CenterPaneMode,
    onSelectGroup: (OratureProjectGroupKey) -> Unit,
    onBookSearchQueryChange: (String) -> Unit,
    onBookClick: (OratureBookUiModel) -> Unit,
    onScheduleGroupDelete: (OratureProjectGroupKey) -> Unit,
    onUndoGroupDelete: (OratureProjectGroupKey) -> Unit,
    onDeleteBook: (Int) -> Unit,
    onNewProjectClick: () -> Unit,
    onImportClick: () -> Unit,
    onWizardModeSelected: (org.bibletranslationtools.otter.common.data.primitives.ProjectMode) -> Unit,
    onWizardBack: () -> Unit,
    onWizardLanguageSelected: (org.bibletranslationtools.otter.common.data.primitives.Language) -> Unit,
    onWizardResourceVersionSelected: (org.bibletranslationtools.orature.ui.viewmodels.OratureResourceVersion) -> Unit,
    onWizardEditionSelected: (org.bibletranslationtools.orature.ui.viewmodels.OratureEditionOption) -> Unit = {},
    onWizardSourceSearchChange: (String) -> Unit,
    onWizardTargetSearchChange: (String) -> Unit,
    onEditionChanged: () -> Unit = {}
) {
    // The project or book an edition change is open for (O1-Q1), or null. Only from home (O1-Q4).
    var editionTarget by remember { mutableStateOf<OratureEditionChangeTarget?>(null) }
    val openGroupEdition = { group: OratureProjectGroupUiModel -> editionTarget = group.editionTarget() }
    val openBookEdition = { book: OratureBookUiModel ->
        editionTarget = OratureEditionChangeTarget(
            projectBookIds = listOf(book.projectBookId),
            editions = listOfNotNull(book.edition),
            bookTitles = mapOf(book.projectBookId to book.title),
            singleBook = true
        )
    }
    editionTarget?.let { target ->
        OratureEditionChangeDialog(
            target = target,
            onDismiss = { editionTarget = null },
            onChanged = onEditionChanged
        )
    }

    // List-detail: Projects, then the selected project's books (or the new-project wizard). A
    // phone-width window shows one at a time with back; a wide one shows them side by side, flush.
    val navigator = rememberListDetailPaneScaffoldNavigator<Any>(
        scaffoldDirective = calculatePaneScaffoldDirective(currentWindowAdaptiveInfo())
            .copy(horizontalPartitionSpacerSize = 0.dp)
    )
    val singlePane = navigator.scaffoldDirective.maxHorizontalPartitions == 1
    val scope = rememberCoroutineScope()
    val showDetail = { scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail) } }
    val backToList = { scope.launch { navigator.navigateBack() } }

    val wizardBack = {
        // Back on the first step cancels the wizard: on a phone, return to Projects.
        val cancels = wizardState.step == WizardStep.SELECT_TYPE
        onWizardBack()
        if (cancels) backToList()
    }
    // System back from the books returns to Projects, and from the wizard steps back through it
    // (the scaffold itself does not handle back).
    PlatformBackHandler(enabled = navigator.canNavigateBack()) {
        if (centerMode == CenterPaneMode.WIZARD) wizardBack() else backToList()
    }

    ListDetailPaneScaffold(
        directive = navigator.scaffoldDirective,
        scaffoldState = navigator.scaffoldState,
        listPane = {
            AnimatedPane {
                OratureProjectsPane(
                    uiState = uiState,
                    // The projects sit on a white pane beside the books, on the page alone.
                    onPane = !singlePane,
                    // JVM: creating a project is not offered while the wizard is docked.
                    showNewProject = centerMode == CenterPaneMode.BOOK_TABLE,
                    onSelectGroup = { key ->
                        onSelectGroup(key)
                        showDetail()
                    },
                    onNewProjectClick = {
                        onNewProjectClick()
                        showDetail()
                    },
                    onImportClick = onImportClick,
                    onUpdateEdition = { group ->
                        onSelectGroup(group.key)
                        openGroupEdition(group)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        },
        detailPane = {
            // The scaffold moves focus into the pane it opens. Without a focus target of its own that
            // lands on the search field and opens the phone keyboard.
            AnimatedPane(modifier = Modifier.focusable()) {
                // Swaps between the book table and the wizard (JVM: mainSectionProperty).
                when (centerMode) {
                    CenterPaneMode.BOOK_TABLE -> OratureBookSection(
                        uiState = uiState,
                        onBack = if (singlePane) ({ backToList() }) else null,
                        onBookSearchQueryChange = onBookSearchQueryChange,
                        onBookClick = onBookClick,
                        onScheduleGroupDelete = onScheduleGroupDelete,
                        onUndoGroupDelete = onUndoGroupDelete,
                        onDeleteBook = onDeleteBook,
                        onChangeGroupEdition = openGroupEdition,
                        onChangeBookEdition = openBookEdition,
                        modifier = Modifier.fillMaxSize()
                    )
                    CenterPaneMode.WIZARD -> OratureProjectWizardSection(
                        state = wizardState,
                        onModeSelected = onWizardModeSelected,
                        onBack = wizardBack,
                        onLanguageSelected = onWizardLanguageSelected,
                        onResourceVersionSelected = onWizardResourceVersionSelected,
                        onEditionSelected = onWizardEditionSelected,
                        onSourceSearchQueryChange = onWizardSourceSearchChange,
                        onTargetSearchQueryChange = onWizardTargetSearchChange,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    )
}

/** Figma: Projects — the title with Import and New Project, then the project cards. */
@Composable
private fun OratureProjectsPane(
    uiState: OratureHomeUiState,
    onPane: Boolean,
    showNewProject: Boolean,
    onSelectGroup: (OratureProjectGroupKey) -> Unit,
    onNewProjectClick: () -> Unit,
    onImportClick: () -> Unit,
    onUpdateEdition: (OratureProjectGroupUiModel) -> Unit,
    modifier: Modifier = Modifier
) {
    // The project whose info sheet is open, or null.
    var infoFor by remember { mutableStateOf<OratureProjectGroupKey?>(null) }
    uiState.projectGroups.find { it.key == infoFor }?.let { group ->
        OratureProjectInfoSheet(group, onDismiss = { infoFor = null })
    }

    Column(modifier = modifier.background(if (onPane) OratureColors.Foreground else OratureColors.Background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(Res.string.projects),
                fontSize = 37.44.sp,
                lineHeight = 43.sp,
                fontWeight = FontWeight.Bold,
                color = OratureColors.RegularText,
                modifier = Modifier.weight(1f)
            )
            HeaderAction(
                // Lucide "import": the one Figma icon with no Material counterpart.
                icon = painterResource(Res.drawable.ic_import),
                label = stringResource(Res.string.`import`),
                containerColor = OratureColors.Foreground,
                contentColor = OratureColors.Primary,
                border = BorderStroke(1.dp, OratureColors.PrimaryLight),
                onClick = onImportClick
            )
            if (showNewProject) {
                HeaderAction(
                    icon = rememberVectorPainter(Icons.Rounded.Add),
                    label = stringResource(Res.string.newProject),
                    containerColor = OratureColors.Primary,
                    contentColor = OratureColors.OnPrimary,
                    onClick = onNewProjectClick
                )
            }
        }

        when {
            uiState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            uiState.isEmptyGroups -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(Res.string.createProjectMessageTitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    // LazyColumn keys must be Bundle-storable on Android, so use a stable String
                    // rather than the OratureProjectGroupKey data class (crashes SaveableStateHolder).
                    items(uiState.projectGroups, key = { it.key.toString() }) { group ->
                        OratureProjectGroupCard(
                            group = group,
                            isSelected = group.key == uiState.selectedGroupKey,
                            onClick = { onSelectGroup(group.key) },
                            onInfoClick = { infoFor = group.key },
                            onUpdateEdition = { onUpdateEdition(group) }
                        )
                    }
                }
            }
        }
    }
}

/** A 44dp square icon button in the Projects header (Figma: Header-Import / Header-New-Project). */
@Composable
private fun HeaderAction(
    icon: Painter,
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    border: BorderStroke? = null
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .background(containerColor)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = contentColor)
    }
}

@Composable
private fun OratureBookSection(
    uiState: OratureHomeUiState,
    // Set when this is the only pane showing: there is then no Projects pane beside it to go to.
    onBack: (() -> Unit)?,
    onBookSearchQueryChange: (String) -> Unit,
    onBookClick: (OratureBookUiModel) -> Unit,
    onScheduleGroupDelete: (OratureProjectGroupKey) -> Unit,
    onUndoGroupDelete: (OratureProjectGroupKey) -> Unit,
    onDeleteBook: (Int) -> Unit,
    onChangeGroupEdition: (OratureProjectGroupUiModel) -> Unit,
    onChangeBookEdition: (OratureBookUiModel) -> Unit,
    modifier: Modifier = Modifier
) {
    val projectDeletedMsg = stringResource(Res.string.projectDeleted)
    val undoLabel = stringResource(Res.string.undo)
    val bookDeletedMsg = stringResource(Res.string.bookDeleted)
    var showMenu by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    // The testament chip: null shows both.
    var anthology by remember { mutableStateOf<Anthology?>(null) }
    var filter by remember { mutableStateOf(BookFilter()) }
    // The book whose actions sheet is open, or null.
    var optionsBookId by remember { mutableStateOf<Int?>(null) }
    val selectedGroup: OratureProjectGroupUiModel? = uiState.selectedGroup
    // The book whose Export dialog is open (JVM: WorkbookExportDialogOpenEvent), or null.
    var exportBookId by remember { mutableStateOf<Int?>(null) }
    // The book running a quick backup (JVM: WorkbookQuickBackupEvent), or null.
    var backupBookId by remember { mutableStateOf<Int?>(null) }
    // The group (its first book's descriptor id) whose Contributors dialog is open, or null.
    var contributorsForId by remember { mutableStateOf<Int?>(null) }
    // Export-finish toast (JVM: WorkbookExportFinishEvent → snackbar notification).
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val exportSuccessMsg = stringResource(Res.string.exportSuccessful)
    val exportFailMsg = stringResource(Res.string.exportFailed)
    val showLocationLabel = stringResource(Res.string.showLocation)
    val canShowLocation = canOpenInFileManager()

    Box(modifier = modifier.background(OratureColors.Background)) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Figma: Narration / Header — white, over the tinted list.
        Column(
            modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(Res.string.goBack),
                        tint = OratureColors.RegularText,
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (selectedGroup != null) {
                        Text(
                            text = stringResource(
                                Res.string.projectTitle,
                                selectedGroup.targetLanguageName,
                                projectModeLabel(selectedGroup.mode)
                            ),
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = OratureColors.RegularText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                Res.string.languagePair,
                                selectedGroup.sourceLanguageName,
                                selectedGroup.targetLanguageName
                            ),
                            fontSize = 14.sp,
                            lineHeight = 28.sp,
                            color = OratureColors.RegularText80,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HeaderAction(
                    icon = rememberVectorPainter(Icons.Rounded.MoreVert),
                    label = stringResource(Res.string.options),
                    containerColor = OratureColors.Foreground,
                    contentColor = OratureColors.RegularText,
                    border = BorderStroke(1.dp, OratureColors.ControlBorder),
                    onClick = { showMenu = true }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BookSearchField(uiState.bookSearchQuery, onBookSearchQueryChange, Modifier.weight(1f))
                HeaderAction(
                    icon = rememberVectorPainter(Icons.Rounded.FilterAlt),
                    label = stringResource(Res.string.filter),
                    containerColor = OratureColors.Foreground,
                    contentColor = OratureColors.RegularText,
                    border = BorderStroke(1.dp, OratureColors.ControlBorder),
                    onClick = { showFilter = true }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TestamentChip(stringResource(Res.string.all), anthology == null) { anthology = null }
                TestamentChip(stringResource(Res.string.oldTestament), anthology == Anthology.OLD_TESTAMENT) {
                    anthology = Anthology.OLD_TESTAMENT
                }
                TestamentChip(stringResource(Res.string.newTestament), anthology == Anthology.NEW_TESTAMENT) {
                    anthology = Anthology.NEW_TESTAMENT
                }
            }
        }
        HorizontalDivider(color = OratureColors.CardBorder)

        val sections = remember(uiState.visibleBooks, anthology, filter) {
            uiState.visibleBooks.sections(anthology, filter)
        }
        when {
            uiState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            uiState.error != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = uiState.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            selectedGroup == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(Res.string.createProjectMessageBody),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                OratureBookList(
                    sections = sections,
                    onBookClick = onBookClick,
                    onBookOptions = { optionsBookId = it.id },
                    groupEditionId = selectedGroup.edition?.main?.id,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showFilter) {
        OratureBookFilterSheet(current = filter, onApply = { filter = it }, onDismiss = { showFilter = false })
    }

    selectedGroup?.books?.find { it.id == optionsBookId }?.let { book ->
        OratureBookSheet(
            book = book,
            onDismiss = { optionsBookId = null },
            onOpen = { onBookClick(book) },
            onBackup = { backupBookId = book.id },
            onExport = { exportBookId = book.id },
            onChangeEdition = { onChangeBookEdition(book) },
            onDelete = {
                onDeleteBook(book.id)
                // Book delete has no undo in Orature — just a warning toast (JVM: bookDeleted).
                scope.launch { snackbarHostState.showSnackbar(bookDeletedMsg) }
            }
        )
    }

    // Figma: Menu-Bottom-Sheet, plus the edition change the project already had.
    if (showMenu) {
        OratureSheet(onDismiss = { showMenu = false }) {
            OratureSheetTitle(stringResource(Res.string.options))
            OratureSheetAction(
                Icons.Rounded.Group, stringResource(Res.string.modifyContributors),
                enabled = selectedGroup?.books?.isNotEmpty() == true,
                onClick = {
                    showMenu = false
                    contributorsForId = selectedGroup?.books?.firstOrNull()?.id
                }
            )
            // Update Edition / Change Edition: move every book to another installed edition (O1-Q1).
            selectedGroup?.edition?.let { edition ->
                OratureSheetAction(
                    Icons.Rounded.SwapHoriz,
                    stringResource(if (edition.updateAvailable) Res.string.updateEdition else Res.string.changeEdition),
                    onClick = {
                        showMenu = false
                        onChangeGroupEdition(selectedGroup)
                    }
                )
            }
            // Delete Project — disabled when any book has progress (JVM: disableWhen
            // books.any { progress > 0 }). Deletes after an undo window.
            OratureSheetAction(
                Icons.Outlined.Delete, stringResource(Res.string.deleteProject),
                color = MaterialTheme.colorScheme.error,
                enabled = selectedGroup != null && selectedGroup.books.none { it.progress > 0.0 },
                onClick = {
                    showMenu = false
                    val key = selectedGroup?.key ?: return@OratureSheetAction
                    onScheduleGroupDelete(key)
                    scope.launch {
                        val r = snackbarHostState.showSnackbar(message = projectDeletedMsg, actionLabel = undoLabel)
                        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) onUndoGroupDelete(key)
                    }
                }
            )
        }
    }

    contributorsForId?.let { id ->
        org.bibletranslationtools.orature.ui.components.OratureContributorDialog(
            workbookDescriptorId = id,
            onDismiss = { contributorsForId = null }
        )
    }

    exportBookId?.let { id ->
        org.bibletranslationtools.orature.ui.components.OratureExportProjectDialog(
            workbookDescriptorId = id,
            onDismiss = { exportBookId = null },
            onFinished = { success, location ->
                exportBookId = null
                scope.launch {
                    val withLocation = success && canShowLocation && location != null
                    val result = snackbarHostState.showSnackbar(
                        message = if (success) exportSuccessMsg else exportFailMsg,
                        actionLabel = if (withLocation) showLocationLabel else null
                    )
                    if (withLocation && result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                        openInFileManager(location)
                    }
                }
            }
        )
    }

    backupBookId?.let { id ->
        org.bibletranslationtools.orature.ui.components.OratureQuickBackup(
            workbookDescriptorId = id,
            onCancelled = { backupBookId = null },
            onFinished = { success, location ->
                backupBookId = null
                scope.launch {
                    val withLocation = success && canShowLocation && location != null
                    val result = snackbarHostState.showSnackbar(
                        message = if (success) exportSuccessMsg else exportFailMsg,
                        actionLabel = if (withLocation) showLocationLabel else null
                    )
                    if (withLocation && result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                        openInFileManager(location)
                    }
                }
            }
        )
    }

        androidx.compose.material3.SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
        )
    }
}

/** Figma: the "Search books" field — tinted, bordered, magnifier first. */
@Composable
private fun BookSearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .background(OratureColors.Background, shape)
            .border(1.dp, OratureColors.ControlBorder, shape)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = OratureColors.RegularText80)
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(stringResource(Res.string.searchBooks), fontSize = 16.sp, lineHeight = 24.sp, color = OratureColors.TextTertiary)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = OratureColors.RegularText, fontSize = 16.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(OratureColors.Primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Figma: the All / Old Testament / New Testament pills over the book list. */
@Composable
private fun TestamentChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(percent = 50)
    Text(
        text = label,
        fontSize = 16.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = if (selected) OratureColors.OnPrimary else OratureColors.RegularText,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) OratureColors.Primary else OratureColors.Foreground)
            .then(if (selected) Modifier else Modifier.border(1.dp, OratureColors.ControlBorder, shape))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** An edition change for every book of this project. */
private fun OratureProjectGroupUiModel.editionTarget() = OratureEditionChangeTarget(
    projectBookIds = books.map { it.projectBookId },
    editions = books.mapNotNull { it.edition }.distinctBy { it.id },
    bookTitles = books.associate { it.projectBookId to it.title },
    singleBook = false
)
