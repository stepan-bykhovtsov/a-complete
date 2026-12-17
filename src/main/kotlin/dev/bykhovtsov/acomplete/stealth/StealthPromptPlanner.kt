package dev.bykhovtsov.acomplete.stealth

import dev.bykhovtsov.acomplete.settings.PromptCommentHandling

/**
 * Pure plan describing how a prompt comment/selection should be handled before stealth insertion.
 */
data class PromptDeletionPlan(
    val deleteStart: Int,
    val deleteEnd: Int,
    val insertionOffset: Int,
    val stripLeadingNewlines: Boolean,
    val leadingIndentationAlreadyPresent: String
) {
    val hasDeletion: Boolean
        get() = deleteEnd > deleteStart
}

/**
 * Pure planning and formatting helpers for prompt comment handling in stealth mode.
 */
object StealthPromptPlanner {

    fun planPromptPreparation(
        handling: PromptCommentHandling,
        hasSelection: Boolean,
        selectionStart: Int,
        selectionEnd: Int,
        startLineStart: Int,
        endLineEnd: Int,
        prefixOnStartLine: String,
        suffixOnEndLine: String,
        defaultInsertionOffset: Int
    ): PromptDeletionPlan {
        if (handling == PromptCommentHandling.MANUAL_DELETE) {
            return PromptDeletionPlan(
                deleteStart = defaultInsertionOffset,
                deleteEnd = defaultInsertionOffset,
                insertionOffset = defaultInsertionOffset,
                stripLeadingNewlines = false,
                leadingIndentationAlreadyPresent = ""
            )
        }

        if (!hasSelection) {
            return PromptDeletionPlan(
                deleteStart = startLineStart,
                deleteEnd = endLineEnd,
                insertionOffset = startLineStart,
                stripLeadingNewlines = true,
                leadingIndentationAlreadyPresent = ""
            )
        }

        if (prefixOnStartLine.isBlank() && suffixOnEndLine.isBlank()) {
            return PromptDeletionPlan(
                deleteStart = startLineStart,
                deleteEnd = endLineEnd,
                insertionOffset = startLineStart,
                stripLeadingNewlines = true,
                leadingIndentationAlreadyPresent = ""
            )
        }

        return PromptDeletionPlan(
            deleteStart = selectionStart,
            deleteEnd = selectionEnd,
            insertionOffset = selectionStart,
            stripLeadingNewlines = true,
            leadingIndentationAlreadyPresent = prefixOnStartLine
        )
    }

    fun formatStealthBufferText(
        generatedCode: String,
        plan: PromptDeletionPlan,
        baseIndentation: String
    ): String {
        val normalized = StealthBuffer.normalizeLineEndings(generatedCode)
        if (!plan.stripLeadingNewlines) {
            return if (normalized.startsWith("\n")) normalized else "\n$normalized"
        }

        val lines = normalized.lines().dropWhile { it.isBlank() }
        if (lines.isEmpty()) return ""

        var result = lines.joinToString("\n")
        val existingPrefix = plan.leadingIndentationAlreadyPresent
        if (existingPrefix.isNotEmpty()) {
            if (existingPrefix.isBlank() && result.startsWith(existingPrefix)) {
                result = result.removePrefix(existingPrefix)
            } else if (existingPrefix.isNotBlank() && baseIndentation.isNotEmpty() && result.startsWith(baseIndentation)) {
                result = result.removePrefix(baseIndentation)
            }
        }
        return result
    }
}
