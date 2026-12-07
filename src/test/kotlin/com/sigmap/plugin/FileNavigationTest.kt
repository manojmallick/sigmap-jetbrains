package com.sigmap.plugin

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class FileNavigationTest : BasePlatformTestCase() {
    fun testNavigateToFileOpensAndSelectsIt() {
        val file = LightVirtualFile("sigmap-context.txt", "context")

        navigateToFile(project, file)

        val editorManager = FileEditorManager.getInstance(project)
        assertTrue(editorManager.isFileOpen(file))
        assertEquals(file, editorManager.selectedFiles.single())
    }
}
