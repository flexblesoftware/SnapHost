package com.snaphost.pro.ui.screens

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.snaphost.pro.R
import com.snaphost.pro.model.EditorTab
import com.snaphost.pro.model.FileNode
import com.snaphost.pro.model.ProjectWorkspace
import com.snaphost.pro.ui.components.ChromeLauncher
import com.snaphost.pro.ui.theme.SnapHostColors
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import kotlinx.coroutines.launch
import org.eclipse.tm4e.core.registry.IThemeSource

private object SoraTextMateBootstrap {
    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        FileProviderRegistry.getInstance().addFileProvider(
            AssetsFileResolver(context.applicationContext.assets)
        )
        loadTheme("dark_plus", "textmate/dark_plus.json", true)
        loadTheme("light_plus", "textmate/light_plus.json", false)
        GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")
        initialized = true
    }

    private fun loadTheme(name: String, assetPath: String, isDark: Boolean) {
        val stream = FileProviderRegistry.getInstance().tryGetInputStream(assetPath) ?: return
        val model = ThemeModel(
            IThemeSource.fromInputStream(stream, assetPath, null),
            name
        ).apply {
            this.isDark = isDark
        }
        ThemeRegistry.getInstance().loadTheme(model)
    }

    fun scopeForFileName(fileName: String): String? {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text.html.basic"
            lower.endsWith(".css") || lower.endsWith(".scss") -> "source.css"
            lower.endsWith(".js") || lower.endsWith(".jsx") || lower.endsWith(".mjs") || lower.endsWith(".cjs") -> "source.js"
            lower.endsWith(".ts") || lower.endsWith(".tsx") -> "source.ts"
            lower.endsWith(".json") -> "source.json"
            lower.endsWith(".md") -> "text.html.markdown"
            else -> null
        }
    }
}

private val CODING_SYMBOLS = listOf(
    "Tab" to "  ",
    "{" to "{",
    "}" to "}",
    "(" to "(",
    ")" to ")",
    "[" to "[",
    "]" to "]",
    "<" to "<",
    ">" to ">",
    "/" to "/",
    "=" to "=",
    ";" to ";",
    "\"" to "\"",
    "'" to "'",
    "=>" to "=>"
)

@Composable
fun EditorScreen(
    workspace: ProjectWorkspace?,
    fileTree: List<FileNode>,
    openTabs: List<EditorTab>,
    activeTabPath: String?,
    isDarkTheme: Boolean,
    onOpenFile: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onContentChanged: (String) -> Unit,
    onSaveActiveTab: () -> Unit,
    onRunAndRebuild: () -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (String, String) -> Unit,
    onDeleteEntry: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var wordWrap by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }

    var createDialogMode by remember { mutableStateOf<String?>(null) } // "file" | "folder"
    var createPathInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<FileNode?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FileNode?>(null) }

    var editorRef by remember { mutableStateOf<CodeEditor?>(null) }
    var boundTabPath by remember { mutableStateOf<String?>(null) }
    var boundScopeName by remember { mutableStateOf<String?>(null) }
    var boundThemeDark by remember { mutableStateOf<Boolean?>(null) }
    var suppressChangeCallback by remember { mutableStateOf(false) }

    val latestOnContentChanged by rememberUpdatedState(onContentChanged)
    val activeTab = openTabs.find { it.relativePath == activeTabPath }

    DisposableEffect(Unit) {
        onDispose {
            editorRef?.release()
            editorRef = null
        }
    }

    if (workspace == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Import or select a project from the Projects tab to start editing.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.width(290.dp)
            ) {
                FileExplorerDrawerContent(
                    projectName = workspace.name,
                    nodes = fileTree,
                    selectedPath = activeTabPath,
                    onSelectFile = { rel ->
                        onOpenFile(rel)
                        scope.launch { drawerState.close() }
                    },
                    onNewFile = {
                        createPathInput = ""
                        createDialogMode = "file"
                    },
                    onNewFolder = {
                        createPathInput = ""
                        createDialogMode = "folder"
                    },
                    onRename = { node ->
                        renameTarget = node
                        renameInput = node.name
                    },
                    onDelete = { node ->
                        deleteTarget = node
                    }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .imePadding()
        ) {
            // Editor Toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.dp, Color.Transparent)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_menu),
                            contentDescription = "File Explorer",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = { editorRef?.undo() },
                        enabled = activeTab != null && !activeTab.isBinary,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_undo),
                            contentDescription = "Undo",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = { editorRef?.redo() },
                        enabled = activeTab != null && !activeTab.isBinary,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_redo),
                            contentDescription = "Redo",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = {
                            wordWrap = !wordWrap
                            editorRef?.isWordwrap = wordWrap
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_wrap),
                            contentDescription = "Word Wrap",
                            modifier = Modifier.size(16.dp),
                            tint = if (wordWrap) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) {
                                editorRef?.searcher?.stopSearch()
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = "Find & Replace",
                            modifier = Modifier.size(16.dp),
                            tint = if (showSearchBar) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    IconButton(
                        onClick = onSaveActiveTab,
                        enabled = activeTab?.isDirty == true,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_save),
                            contentDescription = "Save File",
                            modifier = Modifier.size(18.dp),
                            tint = if (activeTab?.isDirty == true) SnapHostColors.Amber
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = onRunAndRebuild,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SnapHostColors.Emerald),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Run", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Multi-Tab File Bar
            if (openTabs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    openTabs.forEach { tab ->
                        val selected = tab.relativePath == activeTabPath
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.surfaceVariant
                            else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.clickable { onSelectTab(tab.relativePath) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    painter = painterResource(ChromeLauncher.fileIconResForName(tab.fileName, false)),
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = tab.fileName,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (tab.isDirty) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(SnapHostColors.Amber)
                                    )
                                }
                                IconButton(
                                    onClick = { onCloseTab(tab.relativePath) },
                                    modifier = Modifier.size(18.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = "Close Tab",
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            // Find & Replace Bar
            if (showSearchBar && activeTab != null && !activeTab.isBinary) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { q ->
                                searchQuery = q
                                if (q.isNotEmpty()) {
                                    editorRef?.searcher?.search(
                                        q,
                                        EditorSearcher.SearchOptions(false, false)
                                    )
                                } else {
                                    editorRef?.searcher?.stopSearch()
                                }
                            },
                            placeholder = { Text("Find...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { editorRef?.searcher?.gotoPrevious() }) { Text("Prev") }
                        TextButton(onClick = { editorRef?.searcher?.gotoNext() }) { Text("Next") }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text("Replace...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            if (searchQuery.isNotEmpty()) {
                                editorRef?.searcher?.replaceCurrentMatch(replaceQuery)
                            }
                        }) { Text("Replace") }
                        TextButton(onClick = {
                            if (searchQuery.isNotEmpty()) {
                                editorRef?.searcher?.replaceAll(replaceQuery)
                            }
                        }) { Text("All") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            // Main Editor Canvas
            if (activeTab == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "No File Open",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Open the File Explorer drawer from the top-left menu to select or create a file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { scope.launch { drawerState.open() } }) {
                            Text("Open Explorer")
                        }
                    }
                }
            } else if (activeTab.isBinary) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Binary asset (${activeTab.relativePath}) cannot be edited as text.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            SoraTextMateBootstrap.ensureInitialized(ctx)
                            CodeEditor(ctx).apply {
                                typefaceText = Typeface.MONOSPACE
                                typefaceLineNumber = Typeface.MONOSPACE
                                setTextSize(13.5f)
                                tabWidth = 2
                                isWordwrap = wordWrap
                                subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                                    if (!suppressChangeCallback) {
                                        latestOnContentChanged(text.toString())
                                    }
                                }
                                editorRef = this
                            }
                        },
                        update = { editor ->
                            val themeName = if (isDarkTheme) "dark_plus" else "light_plus"
                            if (boundThemeDark != isDarkTheme) {
                                ThemeRegistry.getInstance().setTheme(themeName)
                                editor.colorScheme = TextMateColorScheme.create(ThemeRegistry.getInstance())
                                boundThemeDark = isDarkTheme
                            }

                            val scopeName = SoraTextMateBootstrap.scopeForFileName(activeTab.fileName)
                            if (boundScopeName != scopeName) {
                                editor.setEditorLanguage(
                                    if (scopeName != null) TextMateLanguage.create(scopeName, true)
                                    else EmptyLanguage()
                                )
                                boundScopeName = scopeName
                            }

                            if (boundTabPath != activeTab.relativePath) {
                                suppressChangeCallback = true
                                editor.setText(activeTab.content)
                                boundTabPath = activeTab.relativePath
                                suppressChangeCallback = false
                            }

                            if (editor.isWordwrap != wordWrap) {
                                editor.isWordwrap = wordWrap
                            }
                        }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // Sticky Mobile Coding Symbol Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CODING_SYMBOLS.forEach { (label, insertText) ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.clickable {
                                editorRef?.insertText(insertText, insertText.length)
                            }
                        ) {
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Create File / Folder Dialog
    if (createDialogMode != null) {
        val isFolder = createDialogMode == "folder"
        AlertDialog(
            onDismissRequest = { createDialogMode = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (isFolder) "New Folder" else "New File") },
            text = {
                OutlinedTextField(
                    value = createPathInput,
                    onValueChange = { createPathInput = it },
                    label = { Text(if (isFolder) "Relative folder path (e.g. src/utils)" else "Relative file path (e.g. src/Card.jsx)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = createPathInput.trim().trimStart('/')
                    createDialogMode = null
                    if (clean.isNotEmpty()) {
                        if (isFolder) onCreateFolder(clean) else onCreateFile(clean)
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createDialogMode = null }) { Text("Cancel") }
            }
        )
    }

    // Rename Dialog
    if (renameTarget != null) {
        val target = renameTarget!!
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Rename '${target.name}'") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = renameInput.trim()
                    renameTarget = null
                    if (clean.isNotEmpty() && clean != target.name) {
                        onRenameEntry(target.relativePath, clean)
                    }
                }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Entry Dialog
    if (deleteTarget != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete '${target.name}'?") },
            text = { Text("This action permanently removes ${target.relativePath} from the workspace.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        onDeleteEntry(target.relativePath)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SnapHostColors.Rose)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun FileExplorerDrawerContent(
    projectName: String,
    nodes: List<FileNode>,
    selectedPath: String?,
    onSelectFile: (String) -> Unit,
    onNewFile: () -> Unit,
    onNewFolder: () -> Unit,
    onRename: (FileNode) -> Unit,
    onDelete: (FileNode) -> Unit
) {
    val expandedDirs = remember { mutableStateMapOf("src" to true, "public" to true) }

    Column(modifier = Modifier.fillMaxHeight()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "EXPLORER",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = projectName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(onClick = onNewFile, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_plus),
                        contentDescription = "New File",
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onNewFolder, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_folder),
                        contentDescription = "New Folder",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        val flattened = remember(nodes, expandedDirs.toMap()) {
            buildFlattenedNodes(nodes, 0, expandedDirs)
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(flattened, key = { it.first.relativePath }) { (node, depth) ->
                val isExpanded = expandedDirs[node.relativePath] == true
                val isSelected = !node.isDirectory && node.relativePath == selectedPath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else Color.Transparent
                        )
                        .clickable {
                            if (node.isDirectory) {
                                expandedDirs[node.relativePath] = !isExpanded
                            } else {
                                onSelectFile(node.relativePath)
                            }
                        }
                        .padding(start = (10 + depth * 14).dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (node.isDirectory) {
                        Icon(
                            painter = painterResource(
                                if (isExpanded) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                    } else {
                        Spacer(Modifier.width(18.dp))
                    }

                    Icon(
                        painter = painterResource(
                            ChromeLauncher.fileIconResForName(node.name, node.isDirectory, isExpanded)
                        ),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(16.dp)
                    )

                    Spacer(Modifier.width(8.dp))

                    Text(
                        text = node.name,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(onClick = { onRename(node) }, modifier = Modifier.size(26.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = "Rename",
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onDelete(node) }, modifier = Modifier.size(26.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_trash),
                            contentDescription = "Delete",
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun buildFlattenedNodes(
    nodes: List<FileNode>,
    depth: Int,
    expandedDirs: Map<String, Boolean>
): List<Pair<FileNode, Int>> {
    val result = mutableListOf<Pair<FileNode, Int>>()
    for (node in nodes) {
        result.add(node to depth)
        if (node.isDirectory && expandedDirs[node.relativePath] == true) {
            result.addAll(buildFlattenedNodes(node.children, depth + 1, expandedDirs))
        }
    }
    return result
}
