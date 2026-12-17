package dev.bykhovtsov.acomplete

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.Application
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.CaretModel
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.SelectionModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.module.Module
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.BaseProjectDirectories
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.OrderEnumerator
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.util.Computable
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileListener
import com.intellij.openapi.vfs.VirtualFileSystem
import org.jetbrains.jps.model.module.JpsModuleSourceRootType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets
import javax.swing.Icon

object TestPlatformFakes {

    fun binaryFileType(name: String = "BINARY"): FileType =
        proxyOf(FileType::class.java) { method, _ ->
            when (method.name) {
                "getName" -> name
                "getDisplayName" -> name
                "getDescription" -> name
                "getDefaultExtension" -> "bin"
                "isBinary" -> true
                "isReadOnly" -> true
                else -> defaultValue(method.returnType)
            }
        }

    object FakeVfs : VirtualFileSystem() {
        override fun getProtocol(): String = "mock"
        override fun findFileByPath(path: String): VirtualFile? = null
        override fun refresh(asynchronous: Boolean) {}
        override fun refreshAndFindFileByPath(path: String): VirtualFile? = null
        override fun addVirtualFileListener(listener: VirtualFileListener) {}
        override fun removeVirtualFileListener(listener: VirtualFileListener) {}
        override fun deleteFile(requestor: Any?, vFile: VirtualFile) {}
        override fun moveFile(requestor: Any?, vFile: VirtualFile, newParent: VirtualFile) {}
        override fun renameFile(requestor: Any?, vFile: VirtualFile, newName: String) {}
        override fun createChildFile(requestor: Any?, vDir: VirtualFile, fileName: String): VirtualFile =
            throw UnsupportedOperationException()
        override fun createChildDirectory(requestor: Any?, vDir: VirtualFile, dirName: String): VirtualFile =
            throw UnsupportedOperationException()
        override fun copyFile(
            requestor: Any?,
            virtualFile: VirtualFile,
            newParent: VirtualFile,
            copyName: String
        ): VirtualFile = throw UnsupportedOperationException()
        override fun isReadOnly(): Boolean = false
    }

    class FakeVirtualFile(
        private val fileName: String,
        private val directory: Boolean,
        private var bytes: ByteArray = ByteArray(0),
        private val parentFile: FakeVirtualFile? = null,
        private val customFileType: FileType = PlainTextFileType.INSTANCE,
        var validFlag: Boolean = true,
        var throwOnRead: Boolean = false
    ) : VirtualFile() {

        private val childList = mutableListOf<FakeVirtualFile>()

        fun addDir(name: String, valid: Boolean = true): FakeVirtualFile {
            val dir = FakeVirtualFile(name, directory = true, parentFile = this, validFlag = valid)
            childList.add(dir)
            return dir
        }

        fun addFile(
            name: String,
            text: String,
            fileType: FileType = PlainTextFileType.INSTANCE,
            valid: Boolean = true,
            throwOnRead: Boolean = false
        ): FakeVirtualFile = addBinaryFile(
            name = name,
            bytes = text.toByteArray(StandardCharsets.UTF_8),
            fileType = fileType,
            valid = valid,
            throwOnRead = throwOnRead
        )

        fun addBinaryFile(
            name: String,
            bytes: ByteArray,
            fileType: FileType = PlainTextFileType.INSTANCE,
            valid: Boolean = true,
            throwOnRead: Boolean = false
        ): FakeVirtualFile {
            val file = FakeVirtualFile(
                fileName = name,
                directory = false,
                bytes = bytes,
                parentFile = this,
                customFileType = fileType,
                validFlag = valid,
                throwOnRead = throwOnRead
            )
            childList.add(file)
            return file
        }

        override fun getName(): String = fileName
        override fun getFileSystem(): VirtualFileSystem = FakeVfs
        override fun getPath(): String {
            val p = parentFile?.path ?: return "/$fileName"
            return if (p == "/") "/$fileName" else "$p/$fileName"
        }

        override fun isWritable(): Boolean = true
        override fun isDirectory(): Boolean = directory
        override fun isValid(): Boolean = validFlag
        override fun getParent(): VirtualFile? = parentFile
        override fun getChildren(): Array<VirtualFile> = childList.toTypedArray()
        override fun findChild(name: String): VirtualFile? = childList.firstOrNull { it.name == name }
        override fun getFileType(): FileType = customFileType
        override fun getCharset() = StandardCharsets.UTF_8

        override fun getOutputStream(requestor: Any?, newModificationStamp: Long, newTimeStamp: Long): OutputStream =
            ByteArrayOutputStream()

        override fun contentsToByteArray(): ByteArray {
            if (throwOnRead) throw IOException("Simulated read failure")
            return bytes
        }

        override fun getTimeStamp(): Long = 0L
        override fun getLength(): Long = bytes.size.toLong()
        override fun refresh(asynchronous: Boolean, recursive: Boolean, postRunnable: Runnable?) {}
        override fun getInputStream(): InputStream = ByteArrayInputStream(contentsToByteArray())
    }

    class FakePasswordSafe : PasswordSafe() {
        private val store = mutableMapOf<String, Credentials>()
        override var isRememberPasswordByDefault: Boolean = true
        override val isMemoryOnly: Boolean = true

        override fun get(attributes: CredentialAttributes): Credentials? =
            store[attributes.serviceName]

        override fun set(attributes: CredentialAttributes, credentials: Credentials?, memoryOnly: Boolean) {
            if (credentials == null) {
                store.remove(attributes.serviceName)
            } else {
                store[attributes.serviceName] = credentials
            }
        }

        override fun set(attributes: CredentialAttributes, credentials: Credentials?) {
            set(attributes, credentials, true)
        }

        override fun isPasswordStoredOnlyInMemory(
            attributes: CredentialAttributes,
            credentials: Credentials
        ): Boolean = true
    }

    class FakeFileDocumentManager : FileDocumentManager() {
        private val fileToDoc = mutableMapOf<VirtualFile, Document>()
        private val docToFile = mutableMapOf<Document, VirtualFile>()

        fun register(file: VirtualFile, doc: Document) {
            fileToDoc[file] = doc
            docToFile[doc] = file
        }

        fun registerDocOnly(doc: Document, file: VirtualFile?) {
            if (file != null) {
                docToFile[doc] = file
            } else {
                docToFile.remove(doc)
            }
        }

        override fun getDocument(file: VirtualFile): Document? = fileToDoc[file]
        override fun getCachedDocument(file: VirtualFile): Document? = fileToDoc[file]
        override fun getFile(document: Document): VirtualFile? = docToFile[document]
        override fun saveAllDocuments() {}
        override fun saveDocuments(filter: java.util.function.Predicate<in Document>) {}
        override fun saveDocument(document: Document) {}
        override fun saveDocumentAsIs(document: Document) {}
        override fun getUnsavedDocuments(): Array<Document> = emptyArray()
        override fun isDocumentUnsaved(document: Document): Boolean = false
        override fun isFileModified(file: VirtualFile): Boolean = false
        override fun isPartialPreviewOfALargeFile(document: Document): Boolean = false
        override fun reloadFromDisk(document: Document, project: Project?) {}
        override fun getLineSeparator(file: VirtualFile?, project: Project?): String = "\n"
        override fun requestWriting(document: Document, project: Project?): Boolean = true
        override fun reloadFiles(vararg files: VirtualFile) {}
    }

    fun fakeDocument(text: String): Document {
        val lineStarts = mutableListOf(0)
        for (i in text.indices) {
            if (text[i] == '\n') {
                lineStarts.add(i + 1)
            }
        }
        return proxyOf(Document::class.java) { method, args ->
            when (method.name) {
                "getText" -> {
                    if (args == null || args.isEmpty()) {
                        text
                    } else {
                        val range = args[0] as TextRange
                        text.substring(range.startOffset, range.endOffset)
                    }
                }
                "getTextLength" -> text.length
                "getLineCount" -> lineStarts.size
                "getLineNumber" -> {
                    val offset = (args?.get(0) as Int).coerceIn(0, text.length)
                    var line = 0
                    for (i in lineStarts.indices) {
                        if (lineStarts[i] <= offset) line = i else break
                    }
                    line
                }
                "getLineStartOffset" -> lineStarts[args?.get(0) as Int]
                "getLineEndOffset" -> {
                    val line = args?.get(0) as Int
                    if (line + 1 < lineStarts.size) {
                        lineStarts[line + 1] - 1
                    } else {
                        text.length
                    }
                }
                else -> defaultValue(method.returnType)
            }
        }
    }

    fun fakeProgressIndicator(canceled: Boolean = false): ProgressIndicator =
        proxyOf(ProgressIndicator::class.java) { method, _ ->
            when (method.name) {
                "isCanceled" -> canceled
                else -> defaultValue(method.returnType)
            }
        }

    fun fakeEditor(
        document: Document,
        project: Project?,
        caretOffset: Int = 0,
        selectionStart: Int? = null,
        selectionEnd: Int? = null
    ): Editor {
        val hasSel = selectionStart != null && selectionEnd != null
        val selectionModel = proxyOf(SelectionModel::class.java) { method, _ ->
            when (method.name) {
                "hasSelection" -> hasSel
                "getSelectedText" -> if (hasSel) {
                    document.getText(TextRange(selectionStart, selectionEnd))
                } else null
                "getSelectionStart" -> selectionStart ?: caretOffset
                "getSelectionEnd" -> selectionEnd ?: caretOffset
                else -> defaultValue(method.returnType)
            }
        }
        val caretModel = proxyOf(CaretModel::class.java) { method, _ ->
            when (method.name) {
                "getOffset" -> caretOffset
                else -> defaultValue(method.returnType)
            }
        }
        return proxyOf(Editor::class.java) { method, _ ->
            when (method.name) {
                "getDocument" -> document
                "getProject" -> project
                "getSelectionModel" -> selectionModel
                "getCaretModel" -> caretModel
                else -> defaultValue(method.returnType)
            }
        }
    }

    fun fakeProject(
        projectDir: VirtualFile?,
        contentRoots: Array<VirtualFile> = projectDir?.let { arrayOf(it) } ?: emptyArray(),
        contentSourceRoots: Array<VirtualFile> = emptyArray(),
        excludedFiles: Set<VirtualFile> = emptySet()
    ): Project {
        val fileIndex = proxyOf(ProjectFileIndex::class.java) { method, args ->
            when (method.name) {
                "isExcluded" -> (args?.get(0) as? VirtualFile) in excludedFiles
                else -> defaultValue(method.returnType)
            }
        }

        val rootManager = object : ProjectRootManager() {
            override fun getFileIndex(): ProjectFileIndex = fileIndex
            override fun orderEntries(): OrderEnumerator = throw UnsupportedOperationException()
            override fun orderEntries(modules: Collection<Module>): OrderEnumerator = throw UnsupportedOperationException()
            override fun getContentRootsFromAllModules(): Array<VirtualFile> = contentRoots
            override fun getContentRootUrls(): List<String> = contentRoots.map { it.url }
            override fun getContentRoots(): Array<VirtualFile> = contentRoots
            override fun getContentSourceRoots(): Array<VirtualFile> = contentSourceRoots
            override fun getModuleSourceRoots(rootTypes: Set<JpsModuleSourceRootType<*>>): List<VirtualFile> = emptyList()
            override fun getProjectSdk() = null
            override fun getProjectSdkName(): String? = null
            override fun getProjectSdkTypeName(): String? = null
            override fun setProjectSdk(sdk: com.intellij.openapi.projectRoots.Sdk?) {}
            override fun setProjectSdkName(name: String, sdkTypeName: String) {}
            override fun getModuleRootManager(module: Module): ModuleRootManager = throw UnsupportedOperationException()
        }

        lateinit var projectProxy: Project

        val baseDirs = lazy {
            object : BaseProjectDirectories(projectProxy) {
                override val isProcessing: Boolean = false
                override fun getBaseDirectories(): Set<VirtualFile> =
                    if (projectDir != null) setOf(projectDir) else emptySet()

                override fun getBaseDirectoryFor(virtualFile: VirtualFile): VirtualFile? = projectDir
            }
        }

        projectProxy = proxyOf(Project::class.java) { method, args ->
            when (method.name) {
                "isDefault" -> projectDir == null
                "isDisposed" -> false
                "getService" -> {
                    val serviceClass = args?.get(0) as Class<*>
                    when (serviceClass) {
                        ProjectRootManager::class.java -> rootManager
                        ProjectFileIndex::class.java -> fileIndex
                        BaseProjectDirectories::class.java -> baseDirs.value
                        else -> null
                    }
                }
                else -> defaultValue(method.returnType)
            }
        }
        return projectProxy
    }

    class FakeAppEnvironment(
        val fileDocumentManager: FakeFileDocumentManager = FakeFileDocumentManager(),
        val passwordSafe: FakePasswordSafe = FakePasswordSafe(),
        val settings: dev.bykhovtsov.acomplete.settings.ACompleteSettings = dev.bykhovtsov.acomplete.settings.ACompleteSettings(),
        val service: dev.bykhovtsov.acomplete.service.ACompleteService = dev.bykhovtsov.acomplete.service.ACompleteService()
    ) : Disposable {
        var readAccessAllowed: Boolean = true

        val app: Application = proxyOf(Application::class.java) { method, args ->
            when (method.name) {
                "isReadAccessAllowed" -> readAccessAllowed
                "runReadAction" -> {
                    val arg = args?.get(0)
                    when (arg) {
                        is Computable<*> -> arg.compute()
                        is Runnable -> {
                            arg.run()
                            null
                        }
                        else -> null
                    }
                }
                "isUnitTestMode" -> true
                "isDisposed" -> false
                "getService" -> {
                    val serviceClass = args?.get(0) as Class<*>
                    when (serviceClass) {
                        FileDocumentManager::class.java -> fileDocumentManager
                        PasswordSafe::class.java -> passwordSafe
                        dev.bykhovtsov.acomplete.settings.ACompleteSettings::class.java -> settings
                        dev.bykhovtsov.acomplete.service.ACompleteService::class.java -> service
                        else -> null
                    }
                }
                else -> defaultValue(method.returnType)
            }
        }

        fun install(): FakeAppEnvironment {
            ApplicationManager.setApplication(app, this)
            return this
        }

        override fun dispose() {}

        fun tearDown() {
            Disposer.dispose(this)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> proxyOf(iface: Class<T>, handler: (java.lang.reflect.Method, Array<Any?>?) -> Any?): T {
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Fake(${iface.simpleName})"
                else -> handler(method, args)
            }
        } as T
    }

    private fun defaultValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Double::class.javaPrimitiveType -> 0.0
        Float::class.javaPrimitiveType -> 0.0f
        Short::class.javaPrimitiveType -> 0.toShort()
        Byte::class.javaPrimitiveType -> 0.toByte()
        Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }
}
