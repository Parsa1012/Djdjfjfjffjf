package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.configureAppCheck
import com.example.data.ai.StudyAiRepository
import com.example.data.firebase.StudyRepository
import com.example.data.local.StudyMediaStorage
import com.example.data.model.UiState
import com.example.data.pdf.DocumentExporter
import com.example.data.pdf.PdfToolboxEngine
import com.example.ui.JozveYarViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.screens.NoteDetailScreen
import com.example.ui.screens.NotesLibraryScreen
import com.example.ui.screens.PdfToolsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.SummarizerScreen
import com.example.ui.theme.JozveYarTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            JozveYarTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppContent()
                }
            }
        }
    }
}

@Composable
private fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            MainWorkspace(currentUserId = uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainWorkspace(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: JozveYarViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                val mediaStorage = StudyMediaStorage(app)
                JozveYarViewModel(
                    studyRepository = StudyRepository(db),
                    aiRepository = StudyAiRepository(),
                    mediaStorage = mediaStorage,
                    documentExporter = DocumentExporter(app, mediaStorage),
                    pdfToolboxEngine = PdfToolboxEngine(app, mediaStorage),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val notesState by viewModel.notesState.collectAsStateWithLifecycle()
    val pdfDocsState by viewModel.pdfDocsState.collectAsStateWithLifecycle()
    val selectedNoteId by viewModel.selectedNoteId.collectAsStateWithLifecycle()
    val tablesState by viewModel.selectedNoteTablesState.collectAsStateWithLifecycle()
    val summarizerState by viewModel.summarizerState.collectAsStateWithLifecycle()
    val stagedImages by viewModel.stagedImages.collectAsStateWithLifecycle()
    val stagedPdf by viewModel.stagedPdfFile.collectAsStateWithLifecycle()
    val imageStudioState by viewModel.imageStudioState.collectAsStateWithLifecycle()
    val studioSourceImage by viewModel.studioSourceImage.collectAsStateWithLifecycle()
    val tableStudioState by viewModel.tableStudioState.collectAsStateWithLifecycle()
    val pdfToolState by viewModel.pdfToolState.collectAsStateWithLifecycle()
    val organizerPages by viewModel.organizerPages.collectAsStateWithLifecycle()
    val compressSource by viewModel.compressSourcePdf.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    var currentTab by remember { mutableIntStateOf(0) }
    var studioSubTab by remember { mutableIntStateOf(0) }
    var activeDetailNoteId by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val allNotes = (notesState as? UiState.Success)?.data.orEmpty()
    val activeDetailNote = remember(allNotes, activeDetailNoteId) {
        allNotes.firstOrNull { it.id == activeDetailNoteId }
    }

    if (activeDetailNote != null) {
        NoteDetailScreen(
            note = activeDetailNote,
            tablesState = tablesState,
            exportState = exportState,
            mediaStorage = viewModel.mediaStorage,
            onBack = {
                activeDetailNoteId = null
                viewModel.resetExportState()
            },
            onUpdateNote = { t, s, f, sum, kp ->
                viewModel.updateNoteDetails(activeDetailNote, t, s, f, sum, kp)
            },
            onAddManualTable = { tbl ->
                viewModel.saveGeneratedTableToNote(activeDetailNote.id, tbl)
            },
            onUpdateTable = { tbl ->
                viewModel.updateLearningTable(activeDetailNote.id, tbl)
            },
            onDeleteTable = { tableId ->
                viewModel.deleteLearningTable(activeDetailNote.id, tableId)
            },
            onOpenInTableStudio = {
                activeDetailNoteId = null
                studioSubTab = 1
                currentTab = 2
            },
            onOpenImageInStudio = { localPath ->
                viewModel.loadLocalPathForStudio(localPath)
                activeDetailNoteId = null
                studioSubTab = 0
                currentTab = 2
            },
            onExportPdf = { tables -> viewModel.exportNoteToPdf(activeDetailNote, tables) },
            onExportDocx = { tables -> viewModel.exportNoteToDocx(activeDetailNote, tables) },
            onSaveExportedFileToUri = { file, uri -> viewModel.saveFileToUri(file, uri) },
            onShareFile = { file, mime, title ->
                context.startActivity(viewModel.buildShareIntent(file, mime, title))
            },
            onDismissExport = { viewModel.resetExportState() }
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (currentTab) {
                            0 -> "کتابخانه جزوه‌ها"
                            1 -> "خلاصه‌ساز هوشمند"
                            2 -> "استودیو تصویر و جدول"
                            else -> "ابزارهای PDF"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                actions = {
                    IconButton(
                        onClick = {
                            signOut(credentialManager, scope)
                        },
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = "خروج از حساب"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Rounded.MenuBook, contentDescription = null) },
                    label = { Text("جزوه‌ها") },
                    modifier = Modifier.testTag("nav_library")
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text("خلاصه‌ساز") },
                    modifier = Modifier.testTag("nav_summarizer")
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
                    label = { Text("تصویر و جدول") },
                    modifier = Modifier.testTag("nav_studio")
                )
                NavigationBarItem(
                    selected = currentTab == 3,
                    onClick = { currentTab = 3 },
                    icon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) },
                    label = { Text("ابزار PDF") },
                    modifier = Modifier.testTag("nav_pdf")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> NotesLibraryScreen(
                    notesState = notesState,
                    onOpenNote = { note ->
                        viewModel.selectNote(note.id)
                        activeDetailNoteId = note.id
                    },
                    onCreateNewSummaryClick = { currentTab = 1 },
                    onMoveNoteFolder = { noteId, folder -> viewModel.moveNoteToFolder(noteId, folder) },
                    onDeleteNote = { noteId -> viewModel.deleteNote(noteId) }
                )

                1 -> SummarizerScreen(
                    uiState = summarizerState,
                    stagedImages = stagedImages,
                    stagedPdf = stagedPdf,
                    onAddImages = { uris -> viewModel.addSummarizerImages(uris) },
                    onRemoveImage = { id -> viewModel.removeStagedImage(id) },
                    onAttachPdf = { uri, name -> viewModel.attachPdfForSummarizer(uri, name) },
                    onClearPdf = { viewModel.clearStagedPdf() },
                    onSummarize = { t, s, f, txt, level, tblType ->
                        viewModel.summarizeHandout(t, s, f, txt, level, tblType)
                    },
                    onSummaryOpened = { noteId ->
                        viewModel.resetSummarizerState()
                        viewModel.selectNote(noteId)
                        activeDetailNoteId = noteId
                        currentTab = 0
                    }
                )

                2 -> StudioScreen(
                    initialSubTab = studioSubTab,
                    notesState = notesState,
                    sourceImage = studioSourceImage,
                    imageStudioState = imageStudioState,
                    tableStudioState = tableStudioState,
                    mediaStorage = viewModel.mediaStorage,
                    onPickSourceImage = { uri -> viewModel.loadSourceImageForStudio(uri) },
                    onEnhanceImage = { instruction -> viewModel.enhanceStudioImage(instruction) },
                    onGenerateNewImage = { prompt, style, ratio ->
                        viewModel.generateNewEducationalImage(prompt, style, ratio)
                    },
                    onAttachImageToNote = { note, cap -> viewModel.attachStudioImageToNote(note, cap) },
                    onGenerateTables = { src, type, focus ->
                        viewModel.generateTablesInStudio(src, type, focus)
                    },
                    onSaveTableToNote = { noteId, tbl ->
                        viewModel.saveGeneratedTableToNote(noteId, tbl)
                    },
                    onSaveImageFileToUri = { file, uri -> viewModel.saveFileToUri(file, uri) },
                    onShareFile = { file, mime, title ->
                        context.startActivity(viewModel.buildShareIntent(file, mime, title))
                    }
                )

                else -> PdfToolsScreen(
                    pdfDocsState = pdfDocsState,
                    compressSource = compressSource,
                    organizerPages = organizerPages,
                    pdfToolState = pdfToolState,
                    mediaStorage = viewModel.mediaStorage,
                    onSelectPdfForCompress = { uri, name -> viewModel.selectPdfForCompression(uri, name) },
                    onSelectRecordForCompress = { rec -> viewModel.selectExistingRecordForCompression(rec) },
                    onCompressPdf = { preset, folder -> viewModel.compressSelectedPdf(preset, folder) },
                    onLoadPdfForOrganizer = { uri, name, append -> viewModel.loadPdfIntoOrganizer(uri, name, append) },
                    onLoadRecordForOrganizer = { rec, append -> viewModel.loadRecordIntoOrganizer(rec, append) },
                    onMovePage = { from, to -> viewModel.moveOrganizerPage(from, to) },
                    onRotatePage = { idx -> viewModel.rotateOrganizerPage(idx) },
                    onRemovePage = { idx -> viewModel.removeOrganizerPage(idx) },
                    onClearOrganizer = { viewModel.clearOrganizerPages() },
                    onBuildOrganizerPdf = { name, folder -> viewModel.buildReorderedOrMergedPdf(name, folder) },
                    onMoveRecordFolder = { docId, folder -> viewModel.movePdfRecordToFolder(docId, folder) },
                    onDeleteRecord = { docId -> viewModel.deletePdfRecord(docId) },
                    onSaveFileToUri = { file, uri -> viewModel.saveFileToUri(file, uri) },
                    onShareFile = { file, mime, title ->
                        context.startActivity(viewModel.buildShareIntent(file, mime, title))
                    },
                    onResetToolState = { viewModel.resetPdfToolState() }
                )
            }
        }
    }
}
