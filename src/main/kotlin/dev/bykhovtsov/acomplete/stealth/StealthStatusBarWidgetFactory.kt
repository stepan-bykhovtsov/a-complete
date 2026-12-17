package dev.bykhovtsov.acomplete.stealth

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.util.Consumer
import dev.bykhovtsov.acomplete.util.ACompleteBundle
import java.awt.Component
import java.awt.event.MouseEvent

class StealthStatusBarWidgetFactory : StatusBarWidgetFactory {

    override fun getId(): String = WIDGET_ID

    override fun getDisplayName(): String = ACompleteBundle.message("stealth.statusbar.widget.name")

    override fun isAvailable(project: Project): Boolean = true

    override fun createWidget(project: Project): StatusBarWidget = StealthStatusBarWidget(project)

    override fun disposeWidget(widget: StatusBarWidget) {
        Disposer.dispose(widget)
    }

    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true

    companion object {
        const val WIDGET_ID = "dev.bykhovtsov.acomplete.stealth.StatusBarWidget"
    }
}

private class StealthStatusBarWidget(
    private val project: Project
) : StatusBarWidget, StatusBarWidget.TextPresentation {

    private var statusBar: StatusBar? = null

    override fun ID(): String = StealthStatusBarWidgetFactory.WIDGET_ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) {
        this.statusBar = statusBar
        StealthSessionManager.instance.addStatusListener(this) { changedProject ->
            if (changedProject == null || changedProject === project) {
                ApplicationManager.getApplication().invokeLater({
                    if (!project.isDisposed) {
                        this.statusBar?.updateWidget(ID())
                    }
                }, ModalityState.any())
            }
        }
    }

    override fun getText(): String = StealthSessionManager.instance.getStatusBarText(project)

    override fun getAlignment(): Float = Component.CENTER_ALIGNMENT

    override fun getTooltipText(): String? {
        val text = getText()
        return if (text.isEmpty()) null else ACompleteBundle.message("stealth.statusbar.tooltip")
    }

    override fun getClickConsumer(): Consumer<MouseEvent>? = null

    override fun dispose() {
        statusBar = null
    }
}
