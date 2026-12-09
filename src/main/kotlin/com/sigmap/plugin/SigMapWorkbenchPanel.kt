package com.sigmap.plugin

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SearchTextField
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JTabbedPane

private const val CLI_MISSING = "SigMap CLI not found — install SigMap or set its path in Tools → SigMap."

private fun resolveCommand(project: Project, projectPath: String): GenContextLocator.Command? =
    GenContextLocator.fromOverride(SigMapSettings.getInstance(project).cliPath)
        ?: GenContextLocator.resolve(projectPath)

private fun runCliAsync(
    project: Project,
    args: List<String>,
    onComplete: (SigMapCliResult?) -> Unit,
) {
    val projectPath = project.basePath
    if (projectPath == null) {
        onComplete(null)
        return
    }
    ApplicationManager.getApplication().executeOnPooledThread {
        val command = resolveCommand(project, projectPath)
        val result = command?.let { SigMapCli.run(projectPath, it, args) }
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) onComplete(result)
        }
    }
}

private fun runCliBatchAsync(
    project: Project,
    operations: List<List<String>>,
    onComplete: (List<SigMapCliResult?>) -> Unit,
) {
    val projectPath = project.basePath
    if (projectPath == null) {
        onComplete(operations.map { null })
        return
    }
    ApplicationManager.getApplication().executeOnPooledThread {
        val command = resolveCommand(project, projectPath)
        val results = operations.map { args -> command?.let { SigMapCli.run(projectPath, it, args) } }
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) onComplete(results)
        }
    }
}

private fun openWorkspaceFile(project: Project, relativePath: String) {
    val projectPath = project.basePath ?: return
    val target = File(projectPath, relativePath).canonicalFile
    val root = File(projectPath).canonicalFile
    if (target.path != root.path && !target.path.startsWith(root.path + File.separator)) return
    val virtualFile = LocalFileSystem.getInstance().findFileByIoFile(target) ?: return
    navigateToFile(project, virtualFile)
}

class SigMapWorkbenchPanel(private val project: Project) : JPanel(BorderLayout()) {
    private val tabs = JTabbedPane()

    init {
        border = JBUI.Borders.empty(8)
        tabs.addTab("Ask", AskPanel(project))
        tabs.addTab("Changes", ChangesPanel(project))
        tabs.addTab("Explore", ExplorePanel(project))
        tabs.addTab("Health", HealthPanel(project))
        tabs.addTab("Verify", VerifyPanel(project))
        add(tabs, BorderLayout.CENTER)
    }
}

private data class AskResultRow(val query: String, val result: QueryResult)

private class AskPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {
    private val queryField = SearchTextField(true)
    private val resultModel = DefaultListModel<AskResultRow>()
    private val resultList = JBList(resultModel)
    private val status = JBLabel("Ask about your codebase and open a ranked result.")

    init {
        add(queryField, BorderLayout.NORTH)
        resultList.cellRenderer = object : ColoredListCellRenderer<AskResultRow>() {
            override fun customizeCellRenderer(
                list: JList<out AskResultRow>,
                value: AskResultRow,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean,
            ) {
                append(value.result.rank.toString() + ". " + value.result.file)
                append("  score " + value.result.score, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                (value.result.previewSignature ?: SigMapQuery.relevantSignature(value.result.sigs, value.query))?.let {
                    append("  ·  " + it.trim(), SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
                }
            }
        }
        add(JBScrollPane(resultList), BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        queryField.textEditor.addActionListener { runQuery() }
        resultList.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) resultList.selectedValue?.let { openWorkspaceFile(project, it.result.file) }
            }
        })
    }

    fun setQuery(query: String) {
        queryField.text = query
        queryField.textEditor.requestFocusInWindow()
    }

    private fun runQuery() {
        val text = queryField.text.trim()
        val projectPath = project.basePath ?: return
        if (text.isEmpty()) return
        status.text = "Searching signatures…"
        ApplicationManager.getApplication().executeOnPooledThread {
            val command = resolveCommand(project, projectPath)
            val result = command?.let {
                SigMapCli.run(
                    projectPath,
                    it,
                    listOf("--query", text, "--json", "--top", SigMapQuery.DEFAULT_TOP.toString()),
                    timeoutSeconds = 15,
                )
            }
            val results = result?.json?.let { SigMapQuery.parseResults(it.toString()) }
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                resultModel.clear()
                when {
                    command == null -> status.text = CLI_MISSING
                    result?.json == null -> status.text = result?.error ?: "SigMap returned no search report."
                    results.isNullOrEmpty() -> status.text = "No matches for \"" + text + "\" — try a code symbol or file name. Health shows index status · exit " + (result.exitCode ?: "unknown")
                    else -> {
                        results.forEach { resultModel.addElement(AskResultRow(text, it)) }
                        status.text = results.size.toString() + " files ranked — double-click to open · exit " + (result.exitCode ?: "unknown")
                    }
                }
            }
        }
    }
}

private class ChangesPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {
    private val baseField = JBTextField(SigMapSettings.getInstance(project).reviewBaseRef, 16)
    private val reviewMode = JComboBox(ReviewMode.values())
    private val reviewButton = JButton("Review changes")
    private val status = JBLabel("Review working tree, staged files, or branch changes for scope, tests, security, and impact.")
    private val model = DefaultListModel<ReviewFinding>()
    private val findings = JBList(model)

    init {
        val controls = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        baseField.emptyText.text = "Base ref (optional)"
        baseField.isEnabled = false
        reviewMode.addActionListener { baseField.isEnabled = reviewMode.selectedItem == ReviewMode.BRANCH }
        controls.add(reviewMode)
        controls.add(baseField)
        controls.add(reviewButton)
        add(controls, BorderLayout.NORTH)
        findings.cellRenderer = object : ColoredListCellRenderer<ReviewFinding>() {
            override fun customizeCellRenderer(
                list: JList<out ReviewFinding>,
                value: ReviewFinding,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean,
            ) {
                append(value.severity.uppercase() + "  " + value.type)
                if (value.file.isNotBlank()) append("  ·  " + value.file, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                if (value.message != value.type) append("  ·  " + value.message, SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
            }
        }
        add(JBScrollPane(findings), BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        reviewButton.addActionListener { review() }
        findings.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) findings.selectedValue?.file?.takeIf { it.isNotBlank() }?.let { openWorkspaceFile(project, it) }
            }
        })
    }

    private fun review() {
        val mode = reviewMode.selectedItem as? ReviewMode ?: ReviewMode.WORKTREE
        val args = SigMapCli.reviewArgs(mode, baseField.text)
        status.text = "Reviewing changes…"
        reviewButton.isEnabled = false
        runCliAsync(project, args) { result ->
            reviewButton.isEnabled = true
            model.clear()
            val json = result?.json
            if (json == null) {
                status.text = result?.error ?: CLI_MISSING
                return@runCliAsync
            }
            val summary = json.asJsonObject.getAsJsonObject("summary")
            val fileCount = summary?.get("filesChanged")?.asInt ?: 0
            val count = summary?.get("findings")?.asInt ?: SigMapCli.reviewFindings(json).size
            status.text = fileCount.toString() + " changed files · " + count + " findings · exit " + (result?.exitCode ?: "unknown")
            SigMapCli.reviewFindings(json).forEach(model::addElement)
        }
    }
}

private class ExplorePanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {
    private val refresh = JButton("Load architecture")
    private val status = JBLabel("Browse module summaries and key files.")
    private val model = DefaultListModel<ArchitectureModule>()
    private val modules = JBList(model)

    init {
        val controls = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        controls.add(refresh)
        add(controls, BorderLayout.NORTH)
        modules.cellRenderer = object : ColoredListCellRenderer<ArchitectureModule>() {
            override fun customizeCellRenderer(
                list: JList<out ArchitectureModule>,
                value: ArchitectureModule,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean,
            ) {
                append(value.name)
                append("  " + value.files + " files · " + value.tokens + " tokens", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                value.keyFiles.firstOrNull()?.let { append("  ·  " + it, SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES) }
            }
        }
        add(JBScrollPane(modules), BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        refresh.addActionListener { loadArchitecture() }
        modules.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) modules.selectedValue?.keyFiles?.firstOrNull()?.let { openWorkspaceFile(project, it) }
            }
        })
    }

    private fun loadArchitecture() {
        status.text = "Building architecture map…"
        refresh.isEnabled = false
        runCliAsync(project, listOf("wiki", "--json")) { result ->
            refresh.isEnabled = true
            model.clear()
            if (result?.json == null) {
                status.text = result?.error ?: CLI_MISSING
                return@runCliAsync
            }
            val json = result.json.asJsonObject
            val count = json.get("files")?.asInt ?: 0
            status.text = (json.get("name")?.asString ?: "Workspace") + " · " + count + " files · exit " + (result.exitCode ?: "unknown")
            SigMapCli.architectureModules(result.json).forEach(model::addElement)
        }
    }
}

private class HealthPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {
    private val refresh = JButton("Run diagnostics")
    private val regenerate = JButton("Regenerate")
    private val openContext = JButton("Open context")
    private val copyMcp = JButton("Copy MCP server command")
    private val status = JBLabel("Check CLI, index freshness, context coverage, and MCP wiring.")
    private val model = DefaultListModel<DoctorCheck>()
    private val checks = JBList(model)

    init {
        val controls = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        controls.add(refresh)
        controls.add(regenerate)
        controls.add(openContext)
        controls.add(copyMcp)
        add(controls, BorderLayout.NORTH)
        checks.cellRenderer = object : ColoredListCellRenderer<DoctorCheck>() {
            override fun customizeCellRenderer(
                list: JList<out DoctorCheck>,
                value: DoctorCheck,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean,
            ) {
                append(value.status.uppercase() + "  " + value.label)
                if (value.detail.isNotBlank()) append("  ·  " + value.detail, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                if (value.fix.isNotBlank()) append("  ·  Fix: " + value.fix, SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
            }
        }
        add(JBScrollPane(checks), BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        refresh.addActionListener { runDiagnostics() }
        regenerate.addActionListener { RegenerateAction.runForProject(project) }
        openContext.addActionListener { OpenContextFileAction.openForProject(project) }
        copyMcp.addActionListener {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection("sigmap --mcp"), null)
            status.text = "Copied: sigmap --mcp"
        }
    }

    private fun runDiagnostics() {
        status.text = "Checking workspace…"
        refresh.isEnabled = false
        val operations = listOf(listOf("doctor", "--json"), listOf("--health", "--json"), listOf("--version"))
        runCliBatchAsync(project, operations) { results ->
            refresh.isEnabled = true
            model.clear()
            val doctorResult = results.getOrNull(0)
            val healthResult = results.getOrNull(1)
            val versionResult = results.getOrNull(2)
            if (doctorResult?.json == null) {
                status.text = doctorResult?.error ?: CLI_MISSING
                return@runCliBatchAsync
            }
            val health = healthResult?.json?.takeIf { it.isJsonObject }?.asJsonObject
            val grade = health?.get("grade")?.asString ?: "—"
            val score = health?.get("score")?.asInt?.let { " · " + it + "/100" } ?: ""
            val version = versionResult?.let { SigMapCli.parseVersion(it.stdout) }.orEmpty()
            val compatibility = if (SigMapCli.isSupportedVersion(version)) " · Workbench compatible" else " · upgrade CLI to v8.90.0+"
            val nonZeroExits = listOf("doctor" to doctorResult, "health" to healthResult)
                .mapNotNull { (name, result) -> result?.exitCode?.takeIf { it != 0 }?.let { "$name exit $it" } }
            val exitSummary = if (nonZeroExits.isEmpty()) "" else " · " + nonZeroExits.joinToString(" · ")
            val healthError = healthResult?.error?.takeIf { it.isNotBlank() }?.let { " · Health unavailable: $it" }.orEmpty()
            status.text = "Health " + grade + score + " · SigMap CLI " + version.ifBlank { "unknown" } + compatibility + exitSummary + healthError
            SigMapCli.doctorChecks(doctorResult.json).forEach(model::addElement)
        }
    }
}

private class VerifyPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {
    private val status = JBLabel("Verify a plan or AI answer against the indexed project.")
    private val issueModel = DefaultListModel<VerificationIssue>()
    private val issues = JBList(issueModel)
    private var verifiedFile: File? = null

    init {
        val controls = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        val verifyPlan = JButton("Choose plan")
        val verifyAnswer = JButton("Choose AI answer")
        controls.add(verifyPlan)
        controls.add(verifyAnswer)
        add(controls, BorderLayout.NORTH)
        issues.cellRenderer = object : ColoredListCellRenderer<VerificationIssue>() {
            override fun customizeCellRenderer(
                list: JList<out VerificationIssue>,
                value: VerificationIssue, index: Int, selected: Boolean, hasFocus: Boolean,
            ) {
                append(value.severity.uppercase() + "  " + value.type)
                append("  ·  L" + value.line, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                if (value.evidence.isNotBlank()) append("  ·  " + value.evidence, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                if (value.message.isNotBlank() && value.message != value.type && value.message != value.evidence) {
                    append("\n" + value.message)
                }
                if (value.suggestion.isNotBlank()) append("\n↳ " + value.suggestion, SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
            }
        }
        add(JBScrollPane(issues), BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        verifyPlan.addActionListener { chooseAndVerify("plan") }
        verifyAnswer.addActionListener { chooseAndVerify("answer") }
        issues.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) navigateToIssue(issues.selectedValue)
            }
        })
    }

    private fun chooseAndVerify(mode: String) {
        val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
            .withTitle(if (mode == "plan") "Choose a plan to verify" else "Choose an AI answer to verify")
            .withFileFilter { it.extension.equals("md", true) || it.extension.equals("markdown", true) || it.extension.equals("txt", true) }
        val selectedFile = FileChooser.chooseFile(descriptor, project, null) ?: return
        val projectPath = project.basePath ?: return
        val root = File(projectPath).canonicalFile
        val selected = File(selectedFile.path).canonicalFile
        if (selected.path == root.path || !selected.path.startsWith(root.path + File.separator)) {
            status.text = "Choose a verification file inside this project."
            return
        }
        val relativePath = root.toPath().relativize(selected.toPath()).toString().replace(File.separatorChar, '/')
        verifiedFile = selected
        issueModel.clear()
        val command = if (mode == "plan") "verify-plan" else "verify"
        status.text = if (mode == "plan") "Verifying plan…" else "Verifying answer…"
        runCliAsync(project, listOf(command, relativePath, "--json")) { result ->
            val parsedIssues = SigMapCli.verificationIssues(result?.json)
            parsedIssues.forEach(issueModel::addElement)
            val label = if (mode == "plan") "Plan" else "Answer"
            status.text = if (result?.json == null) {
                result?.error ?: result?.stderr?.ifBlank { result.stdout } ?: CLI_MISSING
            } else if (parsedIssues.isEmpty()) {
                "$label verification complete · no findings · exit ${result.exitCode ?: "unknown"}"
            } else {
                "$label verification complete · ${parsedIssues.size} finding(s) · double-click a finding to open its line · exit ${result.exitCode ?: "unknown"}"
            }
        }
    }

    private fun navigateToIssue(issue: VerificationIssue?) {
        val file = verifiedFile?.takeIf { it.exists() } ?: return
        val virtualFile = LocalFileSystem.getInstance().findFileByIoFile(file) ?: return
        OpenFileDescriptor(project, virtualFile, (issue?.line ?: 1) - 1, 0).navigate(true)
    }
}
