package com.sigmap.plugin

import com.intellij.notification.Notification
import com.intellij.notification.NotificationType
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import java.io.File

abstract class SigMapEditorAction(
    private val markdownOnly: Boolean = false,
) : AnAction() {
    protected abstract fun operationLabel(): String
    protected abstract fun buildArgs(relativePath: String, selectedText: String?): List<String>

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val virtualFile = event.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        val projectPath = project.basePath ?: return
        val root = File(projectPath).canonicalFile
        val file = File(virtualFile.path).canonicalFile
        if (file.path != root.path && !file.path.startsWith(root.path + File.separator)) return

        val relativePath = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/')
        val selectedText = event.getData(CommonDataKeys.EDITOR)?.selectionModel?.selectedText
        val args = buildArgs(relativePath, selectedText)

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Running SigMap " + operationLabel(), true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.text = "Running SigMap " + operationLabel() + "…"
                val command = GenContextLocator.fromOverride(SigMapSettings.getInstance(project).cliPath)
                    ?: GenContextLocator.resolve(projectPath)
                val result = command?.let { SigMapCli.run(projectPath, it, args, 30) }
                val report = result?.json?.toString() ?: result?.error ?: "SigMap CLI was not found."
                val content = if (result?.json != null) {
                    report + "\n\nExit code: " + (result.exitCode ?: "unknown")
                } else {
                    report
                }
                val message = content.take(1400)
                ApplicationManager.getApplication().invokeLater {
                    if (project.isDisposed) return@invokeLater
                    val type = if (result?.exitCode == 0) NotificationType.INFORMATION else NotificationType.WARNING
                    Notifications.Bus.notify(
                        Notification("SigMap", "SigMap: " + operationLabel(), message, type),
                        project,
                    )
                }
            }
        })
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val file = event.getData(CommonDataKeys.VIRTUAL_FILE)
        event.presentation.isEnabled = event.project != null && file != null &&
            (!markdownOnly || file.extension.equals("md", true) || file.extension.equals("markdown", true))
    }
}

class SigMapAskSelectionAction : SigMapEditorAction() {
    override fun operationLabel(): String = "query"

    override fun buildArgs(relativePath: String, selectedText: String?): List<String> {
        val query = selectedText?.trim()?.takeIf { it.isNotEmpty() }?.take(500)
            ?: "Explain " + relativePath
        return listOf("--query", query, "--json", "--top", "10")
    }
}

class SigMapExplainFileAction : SigMapEditorAction() {
    override fun operationLabel(): String = "explain"
    override fun buildArgs(relativePath: String, selectedText: String?): List<String> =
        listOf("explain", relativePath, "--json")
}

class SigMapShowImpactAction : SigMapEditorAction() {
    override fun operationLabel(): String = "impact analysis"
    override fun buildArgs(relativePath: String, selectedText: String?): List<String> =
        listOf("--impact", relativePath, "--json")
}

class SigMapVerifyPlanAction : SigMapEditorAction(markdownOnly = true) {
    override fun operationLabel(): String = "plan verification"
    override fun buildArgs(relativePath: String, selectedText: String?): List<String> =
        listOf("verify-plan", relativePath, "--json")
}

class SigMapVerifyAnswerAction : SigMapEditorAction(markdownOnly = true) {
    override fun operationLabel(): String = "answer verification"
    override fun buildArgs(relativePath: String, selectedText: String?): List<String> =
        listOf("verify", relativePath, "--json")
}
