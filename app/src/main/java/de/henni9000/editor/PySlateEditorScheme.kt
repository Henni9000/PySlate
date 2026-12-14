package de.henni9000.editor

import androidx.core.graphics.ColorUtils
import de.henni9000.model.SYNTAX_PRESETS
import de.henni9000.model.SyntaxColorPalette
import de.henni9000.model.parseHexColorInt
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * Dynamic colorful (and customizable) Sora Editor color scheme for PySlate.
 */
class PySlateEditorScheme(
    private val palette: SyntaxColorPalette = SYNTAX_PRESETS.first(),
    private val accentColorHex: String = "#38BDF8"
) : EditorColorScheme() {

    init {
        applyPalette(palette, accentColorHex)
    }

    fun applyPalette(
        newPalette: SyntaxColorPalette,
        newAccentHex: String
    ) {
        val bg = parseHexColorInt(newPalette.backgroundHex, 0xFF121214.toInt())
        val gutterBg = parseHexColorInt(newPalette.gutterBgHex, 0xFF141417.toInt())
        val activeLine = parseHexColorInt(newPalette.activeLineHex, 0xFF1F1F24.toInt())
        val accent = parseHexColorInt(newAccentHex, 0xFF38BDF8.toInt())
        val selectionBg = ColorUtils.setAlphaComponent(accent, 58)
        val matchedBg = ColorUtils.setAlphaComponent(accent, 42)

        // Core surfaces
        setColor(WHOLE_BACKGROUND, bg)
        setColor(LINE_NUMBER_BACKGROUND, gutterBg)
        setColor(LINE_DIVIDER, 0xFF2E2E34.toInt())
        setColor(CURRENT_LINE, activeLine)
        setColor(LINE_NUMBER, 0xFF71717A.toInt())
        setColor(LINE_NUMBER_CURRENT, accent)

        // Cursor & selection
        setColor(SELECTION_INSERT, accent)
        setColor(SELECTION_HANDLE, accent)
        setColor(SELECTED_TEXT_BACKGROUND, selectionBg)
        setColor(MATCHED_TEXT_BACKGROUND, matchedBg)
        setColor(BLOCK_LINE, 0xFF2D2D35.toInt())
        setColor(BLOCK_LINE_CURRENT, ColorUtils.setAlphaComponent(accent, 140))
        setColor(SCROLL_BAR_THUMB, 0xFF3F3F46.toInt())
        setColor(SCROLL_BAR_THUMB_PRESSED, accent)
        setColor(SCROLL_BAR_TRACK, gutterBg)

        // Auto-completion popup
        setColor(COMPLETION_WND_BACKGROUND, 0xFF18181B.toInt())
        setColor(COMPLETION_WND_CORNER, accent)
        setColor(COMPLETION_WND_TEXT_PRIMARY, 0xFFFFFFFF.toInt())
        setColor(COMPLETION_WND_TEXT_SECONDARY, 0xFFA1A1AA.toInt())
        setColor(COMPLETION_WND_ITEM_CURRENT, activeLine)

        // Diagnostic underlines
        setColor(PROBLEM_ERROR, 0xFFFB7185.toInt())
        setColor(PROBLEM_WARNING, 0xFFFBBF24.toInt())
        setColor(PROBLEM_TYPO, accent)

        // Python syntax tokens
        setColor(TEXT_NORMAL, parseHexColorInt(newPalette.identifierHex, 0xFFF4F4F5.toInt()))
        setColor(KEYWORD, parseHexColorInt(newPalette.keywordHex, 0xFFF472B6.toInt()))
        setColor(OPERATOR, parseHexColorInt(newPalette.operatorHex, 0xFF94A3B8.toInt()))
        setColor(LITERAL, parseHexColorInt(newPalette.stringHex, 0xFFFBBF24.toInt()))
        setColor(ATTRIBUTE_VALUE, parseHexColorInt(newPalette.numberHex, 0xFF34D399.toInt()))
        setColor(FUNCTION_NAME, parseHexColorInt(newPalette.functionHex, 0xFF38BDF8.toInt()))
        setColor(ATTRIBUTE_NAME, parseHexColorInt(newPalette.builtinHex, 0xFF67E8F9.toInt()))
        setColor(ANNOTATION, parseHexColorInt(newPalette.decoratorHex, 0xFFC084FC.toInt()))
        setColor(IDENTIFIER_VAR, parseHexColorInt(newPalette.selfVarHex, 0xFFFB7185.toInt()))
        setColor(IDENTIFIER_NAME, parseHexColorInt(newPalette.identifierHex, 0xFFF4F4F5.toInt()))
        setColor(COMMENT, parseHexColorInt(newPalette.commentHex, 0xFF71717A.toInt()))
        setColor(NON_PRINTABLE_CHAR, 0xFF52525B.toInt())
    }
}
