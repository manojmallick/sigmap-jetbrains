package com.sigmap.plugin

import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile

internal fun navigateToFile(project: Project, file: VirtualFile) {
    OpenFileDescriptor(project, file).navigate(true)
}
