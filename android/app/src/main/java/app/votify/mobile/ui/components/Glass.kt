package app.votify.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.votify.mobile.data.CustomPrefs
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild

/**
 * ОБЩЕЕ СТЕКЛО ДЛЯ ВСЕГО ПРИЛОЖЕНИЯ.
 *
 * Раньше нижняя панель и интерфейс настраивались раздельно: панель брала
 * navBarAlpha/navBarBlur и умела настоящее размытие (haze), а карточки брали
 * cardsAlpha/cardsBlur и рисовали просто полупрозрачный градиент без блюра —
 * поэтому в интерфейсе был виден «только цвет», а не матовое стекло.
 *
 * Теперь есть одна формула ([GlassSpec]) и один источник размытия ([LocalHazeState]),
 * общие для панели и для всех поверхностей интерфейса.
 */

/** Общее состояние размытия: источник — слой обоев, потребители — стеклянные поверхности. */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/**
 * Единый базовый тон стекла — тот же, что у нижней панели.
 * Благодаря этому кнопки, пилюли и панели выглядят одним материалом.
 */
val GlassBaseColor: Color = Color(0xFF121212)

/**
 * ЕДИНАЯ формула стекла — одна и та же для нижней панели и для интерфейса.
 *
 * @param enabled включён ли режим Liquid Glass
 * @param alphaFraction прозрачность 0..1 (1 — самое прозрачное стекло)
 * @param blurDp запрошенная сила размытия 0..60 dp
 */
data class GlassSpec(
    val enabled: Boolean,
    val alphaFraction: Float,
    val blurDp: Int,
    val glassType: String = "balance",
) {
    val normalizedType: String
        get() = when (glassType) {
            "frosted", "vivid", "clear" -> glassType
            else -> "balance"
        }

    /** Тон матового стекла поверх размытого фона с учётом типа стекла. */
    val tintAlpha: Float
        get() = when {
            !enabled -> 1f
            normalizedType == "frosted" -> (0.34f + (1f - alphaFraction) * 0.44f).coerceIn(0.28f, 0.82f)
            normalizedType == "vivid" -> (0.10f + (1f - alphaFraction) * 0.28f).coerceIn(0.08f, 0.45f)
            normalizedType == "clear" -> ((1f - alphaFraction) * 0.20f + 0.02f).coerceIn(0.02f, 0.28f)
            else -> ((1f - alphaFraction) * 0.48f + 0.08f).coerceIn(0.08f, 0.68f)
        }

    /**
     * Сила размытия адаптируется под тип стекла и ползунок 0..60 dp
     * (0 отключает размытие, иначе масштабируется плавно без жёсткой фиксации 18..24).
     */
    val effectiveBlurDp: Int
        get() = when {
            !enabled || blurDp <= 0 -> 0
            normalizedType == "frosted" -> (blurDp * 1.45f).toInt().coerceIn(4, 60)
            normalizedType == "vivid" -> (blurDp * 0.90f).toInt().coerceIn(2, 48)
            normalizedType == "clear" -> (blurDp * 0.60f).toInt().coerceIn(1, 32)
            else -> blurDp.coerceIn(1, 52)
        }

    /** Зернистость матового стекла для haze (ощутимее у матового стекла). */
    val noiseFactor: Float
        get() = when {
            !enabled -> 0f
            normalizedType == "frosted" -> 0.24f
            normalizedType == "vivid" -> 0.02f
            normalizedType == "clear" -> 0f
            else -> 0.06f
        }

    /** Тонкая светлая кромка стекла. */
    val borderAlpha: Float
        get() = when {
            !enabled -> 0.08f
            normalizedType == "frosted" -> (0.12f + alphaFraction * 0.10f).coerceIn(0.10f, 0.22f)
            normalizedType == "vivid" -> (0.18f + alphaFraction * 0.16f).coerceIn(0.14f, 0.34f)
            normalizedType == "clear" -> (0.14f + alphaFraction * 0.12f).coerceIn(0.10f, 0.26f)
            else -> (0.06f + alphaFraction * 0.08f).coerceIn(0.05f, 0.14f)
        }

    /** Оттенок стекла в зависимости от выбранного типа (нейтральный, без цветного RGB-тона). */
    fun resolveTintColor(
        baseColor: Color,
        isDark: Boolean,
    ): Color {
        if (!enabled) return baseColor
        return when (normalizedType) {
            "frosted" -> if (isDark) lerp(baseColor, Color(0xFF3A3A3F), 0.36f) else lerp(baseColor, Color.White, 0.45f)
            "vivid" -> if (isDark) lerp(baseColor, Color(0xFF28282C), 0.25f) else Color.White
            "clear" -> if (isDark) lerp(baseColor, Color(0xFF0A0A0D), 0.55f) else Color.White
            else -> baseColor
        }
    }

    /** Цвет блика/рамки стекла. */
    fun resolveBorderColor(isDark: Boolean): Color =
        if (isDark) Color.White.copy(alpha = borderAlpha)
        else Color.Black.copy(alpha = (borderAlpha * 0.65f).coerceIn(0.05f, 0.18f))
}

/** Собирает [GlassSpec] из переданных настроек (без чтения CompositionLocal). */
fun CustomPrefs.toGlassSpec(): GlassSpec = GlassSpec(
    enabled = glassEnabled,
    alphaFraction = if (glassEnabled) (glassAlpha.coerceIn(0, 100) / 100f) else 0f,
    blurDp = glassBlur.coerceIn(0, 60),
    glassType = glassType,
)

/**
 * Собирает [GlassSpec] из текущих настроек интерфейса.
 *
 * Читает [LocalCustomPrefs], поэтому вызывать только ВНУТРИ провайдера настроек.
 * Там, где настройки известны напрямую (например при формировании самой палитры),
 * используйте [toGlassSpec], иначе возьмутся значения по умолчанию.
 */
@Composable
fun rememberGlassSpec(): GlassSpec = LocalCustomPrefs.current.toGlassSpec()

/**
 * Настоящее матовое стекло: размывает то, что лежит ПОД поверхностью, ровно как
 * нижняя панель.
 *
 * Важно про haze 0.7.x: размывается содержимое узла-источника, а узел с эффектом
 * не должен быть его потомком. Поэтому источник (слой обоев) лежит рядом, а не
 * внутри содержимого. Если блюр недоступен (стекло выключено, нет источника или
 * нулевой радиус) — рисуем плотную заливку, чтобы поверхность не «пропала».
 */
@Composable
fun Modifier.votifyGlass(
    shape: Shape,
    baseColor: Color,
    spec: GlassSpec = rememberGlassSpec(),
    hazeState: HazeState? = LocalHazeState.current,
    showBorder: Boolean = false,
    borderWidth: Dp = 0.6.dp,
): Modifier {
    val isDark = app.votify.mobile.ui.theme.LocalVotifyPalette.current.isDark
    val resolvedBase = if (!isDark && baseColor == GlassBaseColor) Color(0xFFF2F2F7) else baseColor
    val resolvedTint = spec.resolveTintColor(resolvedBase, isDark)
    val resolvedTintAlpha = if (isDark) spec.tintAlpha else spec.tintAlpha.coerceAtLeast(0.84f)
    val blurDp = spec.effectiveBlurDp
    val noise = spec.noiseFactor

    val surfaceModifier = if (spec.enabled && hazeState != null && blurDp > 0) {
        val style = androidx.compose.runtime.remember(resolvedTint, resolvedTintAlpha, blurDp, noise) {
            HazeStyle(
                tint = resolvedTint.copy(alpha = resolvedTintAlpha),
                blurRadius = blurDp.dp,
                noiseFactor = noise,
            )
        }
        this
            .clip(shape)
            .hazeChild(
                state = hazeState,
                shape = shape,
                style = style,
            )
    } else if (spec.enabled) {
        this
            .clip(shape)
            .background(resolvedTint.copy(alpha = resolvedTintAlpha))
    } else {
        this
            .clip(shape)
            .background(resolvedBase.copy(alpha = 1f))
    }

    return if (showBorder && spec.enabled) {
        surfaceModifier.border(
            width = borderWidth,
            color = spec.resolveBorderColor(isDark),
            shape = shape,
        )
    } else {
        surfaceModifier
    }
}
