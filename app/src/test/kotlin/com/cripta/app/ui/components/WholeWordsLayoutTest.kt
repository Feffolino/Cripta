package com.cripta.app.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import com.cripta.app.ui.theme.CriptaTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import com.cripta.app.Strings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * No line of the shared text components ends inside a word, at 320dp and 360dp wide, font scale 1.0
 * and 2.0. Whole screens need the vault (database, Hilt) and cannot run on the JVM: the components
 * the screens are built from are what is checked here; the screens themselves are checked on a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WholeWordsLayoutTest {
    @get:Rule val rule = createComposeRule()

    /** The four tab names of every language the app ships. */
    private val tabsByLanguage = mapOf(
        "en" to listOf("Home", "Collection", "Download", "Settings"),
        "it" to listOf("Home", "Raccolta", "Download", "Impostazioni"),
        "de" to listOf("Startseite", "Sammlung", "Download", "Einstellungen"),
        "es" to listOf("Inicio", "Colección", "Descargas", "Ajustes"),
        "fr" to listOf("Accueil", "Collection", "Téléchargement", "Paramètres"),
        "hi" to listOf("होम", "संग्रह", "डाउनलोड", "सेटिंग"),
        "ja" to listOf("ホーム", "コレクション", "ダウンロード", "設定"),
        "ko" to listOf("홈", "컬렉션", "다운로드", "설정"),
        "pt" to listOf("Início", "Coleção", "Download", "Configurações"),
        "ru" to listOf("Главная", "Коллекция", "Скачивание", "Настройки"),
        "zh" to listOf("首页", "媒体库", "下载", "设置"),
        "ar" to listOf("الرئيسية", "المجموعة", "التنزيل", "الإعدادات"),
    )

    private val widths = listOf(320, 360)
    private val fontScales = listOf(1.0f, 2.0f)

    private fun layouts(): List<TextLayoutResult> {
        val out = mutableListOf<TextLayoutResult>()
        rule.onAllNodes(SemanticsMatcher("has text layout") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true)
            .fetchSemanticsNodes().forEach { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                out += results
            }
        return out
    }

    private class Setup(val width: Int, val scale: Float, val content: @androidx.compose.runtime.Composable () -> Unit)

    private var setup by mutableStateOf<Setup?>(null)

    @Before
    fun host() {
        Strings.init(RuntimeEnvironment.getApplication())
        rule.setContent {
            val s = setup ?: return@setContent
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, s.scale)) {
                CriptaTheme { Row(Modifier.width(s.width.dp)) { s.content() } }
            }
        }
    }

    private fun check(what: String, width: Int, scale: Float, requireLayout: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit) {
        setup = Setup(width, scale, content)
        rule.waitForIdle()
        if (!requireLayout) return
        val all = layouts()
        assertTrue("$what at ${width}dp, scale $scale: no text was laid out", all.isNotEmpty())
        all.filter { it.splitsAWord() }.forEach {
            throw AssertionError("$what at ${width}dp, scale $scale splits a word: \"${it.layoutInput.text.text}\"")
        }
    }

    /**
     * The navigation bar's names are one line each: what must hold is that none is cut. A cell is
     * (width - 32 - 6) / 4 wide (the open tab 2.4 shares of 5.4 with large text), 4dp of padding each side.
     */
    @Test
    fun navigationBarLabelsAreNotCut() {
        val cut = mutableListOf<String>()
        for ((language, labels) in tabsByLanguage) for (w in widths) for (scale in fontScales) {
            val large = scale >= 1.6f
            val inner = w - 32f - 6f
            labels.forEachIndexed { i, label ->
                // Large text: only the open tab (here the second) has a name.
                if (large && i != 1) return@forEachIndexed
                val cell = if (large) inner * 2.4f / 5.4f else inner / 4f
                val sp = if (large) 16f / scale else 12f * minOf(scale, 1.15f) / scale
                var result: TextLayoutResult? = null
                check("nav label $language/$label", w, scale, requireLayout = false) {
                    LabelText(
                        label, Modifier.width((cell - 8f).dp),
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(
                            fontSize = sp.sp, lineHeight = (sp * 1.2f).sp, letterSpacing = 0.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        ),
                        onTextLayout = { result = it },
                    )
                }
                if (result?.hasVisualOverflow == true) cut += "$language \"$label\" at ${w}dp, scale $scale"
            }
        }
        assertTrue("names cut by the bar: $cut", cut.isEmpty())
    }

    @Test
    fun narrowTitlesStayWhole() {
        val titles = listOf("Impostazioni dell'archivio", "Einstellungen und Datenschutz", "Téléchargement terminé", "Paramètres avancés du coffre")
        for (title in titles) for (w in widths) for (scale in fontScales) {
            check("WholeWordText \"$title\"", w, scale) {
                WholeWordText(title, Modifier.width((w / 2).dp), maxLines = 3, minScale = 0.7f)
            }
        }
    }
}
