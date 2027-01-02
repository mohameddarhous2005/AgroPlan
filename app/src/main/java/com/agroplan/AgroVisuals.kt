package com.agroplan

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin

enum class AgroGlyphType { HOME, CROP, TREE, FRUIT, WEATHER, CAMERA, RECORDS, LOCATION, SETTINGS, AI, SHOP, MIX, BACKUP, LANGUAGE }

fun agroGlyphTypeFromLegacy(value: String): AgroGlyphType = when {
    value.contains("\uD83D\uDCF7") || value.contains("camera", true) -> AgroGlyphType.CAMERA
    value.contains("\uD83C\uDF24") || value.contains("weather", true) -> AgroGlyphType.WEATHER
    value.contains("\uD83D\uDCCB") || value.contains("record", true) -> AgroGlyphType.RECORDS
    value.contains("\uD83C\uDF33") -> AgroGlyphType.TREE
    listOf("\uD83C\uDF47", "\uD83C\uDF4B", "\uD83C\uDF4E", "\uD83C\uDF51", "\uD83C\uDF53", "\uD83E\uDED2").any { value.contains(it) } -> AgroGlyphType.FRUIT
    value.contains("\uD83C\uDFE0") || value.contains("home", true) -> AgroGlyphType.HOME
    value.contains("\uD83D\uDCCD") || value.contains("location", true) -> AgroGlyphType.LOCATION
    value.contains("\u2699") || value.contains("setting", true) -> AgroGlyphType.SETTINGS
    value.contains("\uD83D\uDED2") || value.contains("\uD83D\uDCB0") -> AgroGlyphType.SHOP
    value.contains("\uD83E\uDDEA") -> AgroGlyphType.MIX
    value.contains("\uD83D\uDCBE") -> AgroGlyphType.BACKUP
    value.contains("\uD83C\uDF31") || value.contains("\uD83C\uDF33") ||
        value.contains("\uD83C\uDF3F") || value.contains("crop", true) -> AgroGlyphType.CROP
    value.contains("\uD83E\uDD16") || value.contains("\uD83E\uDDE0") -> AgroGlyphType.AI
    value.contains("\uD83C\uDF10") -> AgroGlyphType.LANGUAGE
    else -> AgroGlyphType.RECORDS
}

@Composable
fun AgroGlyph(
    type: AgroGlyphType,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    iconSize: Dp = 30.dp
) {
    val profile = LocalUiSettings.current.visualProfile()
    val transition = rememberInfiniteTransition(label = "agro-glyph")
    val phase by if (profile.animationsEnabled) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(2200, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "glyph-phase"
        )
    } else rememberUpdatedState(0f)
    val scale = if (selected && profile.animationsEnabled) 1.08f else 1f
    val mode = LocalUiSettings.current.experienceMode
    val gold = if (mode == VisualExperienceMode.NEON_GARDEN) Color(0xFFFFD66B) else Color(0xFFFFA726)
    val green = when (mode) {
        VisualExperienceMode.NEON_GARDEN -> Color(0xFF6DFFD0)
        VisualExperienceMode.WARM_HARVEST -> Color(0xFF607D3B)
        else -> Color(0xFF39A866)
    }

    Canvas(
        modifier.size(iconSize).graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationZ = if (type == AgroGlyphType.CROP && profile.animationsEnabled) sin(phase * 3.14f) * 4f else 0f
            translationY = if (selected && profile.animationsEnabled) -2f * sin(phase * 3.14f) else 0f
        }
    ) {
        val w = size.width
        val h = size.height
        val u = minOf(w, h) / 48f
        val center = Offset(w / 2, h / 2)
        val shadow = Color(0xFF17382C).copy(alpha = 0.20f)
        when (type) {
            AgroGlyphType.CROP -> {
                drawLine(shadow, Offset(center.x + 1.5f * u, h * .83f), Offset(center.x + 2f * u, h * .40f), 5f * u)
                drawLine(green, Offset(center.x, h * .82f), Offset(center.x, h * .38f), 4f * u)
                val leaf = Brush.linearGradient(listOf(Color(0xFFB6F36D), green, Color(0xFF18734A)))
                withTransform({ rotate(-26f, Offset(w * .44f, h * .49f)) }) {
                    drawOval(leaf, Offset(w * .13f, h * .27f), Size(w * .44f, h * .25f))
                }
                withTransform({ rotate(24f, Offset(w * .53f, h * .43f)) }) {
                    drawOval(leaf, Offset(w * .44f, h * .17f), Size(w * .43f, h * .25f))
                }
                withTransform({ rotate(-8f, center) }) {
                    drawOval(Brush.linearGradient(listOf(Color(0xFF8FE27E), green)), Offset(w * .28f, h * .45f), Size(w * .42f, h * .23f))
                }
                drawLine(Color.White.copy(alpha = .75f), Offset(w * .24f, h * .43f), Offset(w * .45f, h * .49f), 1.2f * u)
            }
            AgroGlyphType.TREE -> {
                drawLine(Color(0xFF81573A), Offset(center.x, h * .87f), Offset(center.x, h * .43f), 5f * u)
                drawLine(Color(0xFF81573A), Offset(center.x, h * .59f), Offset(w * .27f, h * .35f), 3f * u)
                drawLine(Color(0xFF81573A), Offset(center.x, h * .55f), Offset(w * .75f, h * .31f), 3f * u)
                listOf(.34f to .34f, .50f to .22f, .67f to .32f, .40f to .46f, .61f to .45f).forEachIndexed { index, (x, y) ->
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xFFB6EA79), green, Color(0xFF18734A))),
                        w * (.17f + (index % 2) * .02f),
                        Offset(w * x, h * y)
                    )
                }
            }
            AgroGlyphType.FRUIT -> {
                drawOval(Brush.linearGradient(listOf(Color(0xFFFFD982), Color(0xFFEE8839), Color(0xFFC64231))), Offset(w * .16f, h * .37f), Size(w * .40f, h * .45f))
                drawOval(Brush.linearGradient(listOf(Color(0xFFFFF0A0), Color(0xFFE7B938), Color(0xFF9A8030))), Offset(w * .48f, h * .33f), Size(w * .37f, h * .49f))
                drawOval(Brush.linearGradient(listOf(Color(0xFFFF9286), Color(0xFFDC3C4E), Color(0xFF8F1739))), Offset(w * .35f, h * .47f), Size(w * .34f, h * .37f))
                drawOval(Brush.linearGradient(listOf(Color(0xFFAEEB79), green)), Offset(w * .42f, h * .14f), Size(w * .25f, h * .16f))
                drawCircle(Color.White.copy(alpha = .65f), w * .035f, Offset(w * .29f, h * .51f))
                drawCircle(Color.White.copy(alpha = .65f), w * .59f, Offset(w * .60f, h * .47f))
            }
            AgroGlyphType.WEATHER -> {
                drawCircle(gold.copy(alpha = .22f), w * .38f, Offset(w * .68f, h * .30f))
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF6A5), gold, Color(0xFFE18422))), w * .24f, Offset(w * .68f, h * .30f))
                val cloud = Brush.linearGradient(listOf(Color.White, Color(0xFFD8ECE8), Color(0xFF82A99A)))
                drawCircle(cloud, w * .22f, Offset(w * .34f, h * .61f))
                drawCircle(cloud, w * .29f, Offset(w * .54f, h * .52f))
                drawCircle(cloud, w * .21f, Offset(w * .73f, h * .62f))
                drawRoundRect(cloud, Offset(w * .20f, h * .57f), androidx.compose.ui.geometry.Size(w * .63f, h * .24f), CornerRadius(w * .12f))
                drawLine(Color(0xFF4AA3C7), Offset(w * .38f, h * .82f), Offset(w * .33f, h * .92f), 2f * u)
                drawLine(Color(0xFF4AA3C7), Offset(w * .62f, h * .82f), Offset(w * .57f, h * .92f), 2f * u)
            }
            AgroGlyphType.CAMERA -> {
                drawRoundRect(shadow, Offset(w * .09f, h * .29f), androidx.compose.ui.geometry.Size(w * .84f, h * .58f), CornerRadius(9f * u))
                drawRoundRect(Brush.linearGradient(listOf(Color(0xFFB6D9D2), Color(0xFF456A64), Color(0xFF203D39))), Offset(w * .08f, h * .25f), androidx.compose.ui.geometry.Size(w * .84f, h * .58f), CornerRadius(9f * u))
                drawRoundRect(green, Offset(w * .30f, h * .17f), androidx.compose.ui.geometry.Size(w * .31f, h * .13f), CornerRadius(4f * u))
                drawCircle(Color(0xFF172A2A), w * .24f, center)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFBAF8E5), Color(0xFF31A79C), Color(0xFF143D4A))), w * .18f, center)
                drawCircle(Color.White.copy(alpha = .82f), w * .055f, Offset(w * .44f, h * .41f))
                if (profile.animationsEnabled) drawCircle(Color.White.copy(alpha = .45f * phase), w * .24f, center, style = Stroke(1.4f * u))
            }
            AgroGlyphType.HOME -> {
                val roof = Path().apply {
                    moveTo(w * .08f, h * .49f); lineTo(w * .50f, h * .12f); lineTo(w * .92f, h * .49f); lineTo(w * .84f, h * .55f); lineTo(w * .50f, h * .27f); lineTo(w * .16f, h * .55f); close()
                }
                drawPath(roof, Brush.linearGradient(listOf(gold, Color(0xFFE17A2D))))
                drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFF1D0), Color(0xFFDCC39B))), Offset(w * .20f, h * .48f), androidx.compose.ui.geometry.Size(w * .60f, h * .42f), CornerRadius(4f * u))
                drawRoundRect(green, Offset(w * .43f, h * .62f), androidx.compose.ui.geometry.Size(w * .16f, h * .28f), CornerRadius(3f * u))
            }
            AgroGlyphType.RECORDS -> {
                drawRoundRect(shadow, Offset(w * .18f, h * .13f), androidx.compose.ui.geometry.Size(w * .67f, h * .78f), CornerRadius(8f * u))
                drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFFDF1), Color(0xFFE9D5A7))), Offset(w * .12f, h * .10f), androidx.compose.ui.geometry.Size(w * .67f, h * .78f), CornerRadius(8f * u))
                drawRoundRect(green, Offset(w * .22f, h * .06f), androidx.compose.ui.geometry.Size(w * .46f, h * .15f), CornerRadius(6f * u))
                repeat(3) { index ->
                    val y = h * (.40f + index * .15f)
                    drawCircle(gold, 2.2f * u, Offset(w * .28f, y))
                    drawRoundRect(Color(0xFF7B8F80), Offset(w * .37f, y - 1.4f * u), androidx.compose.ui.geometry.Size(w * .30f, 2.8f * u), CornerRadius(2f * u))
                }
            }
            AgroGlyphType.LOCATION -> {
                val pin = Path().apply {
                    moveTo(center.x, h * .96f); cubicTo(w * .35f, h * .62f, w * .16f, h * .52f, w * .18f, h * .35f)
                    cubicTo(w * .18f, h * .07f, w * .82f, h * .07f, w * .82f, h * .35f)
                    cubicTo(w * .84f, h * .52f, w * .65f, h * .62f, center.x, h * .96f); close()
                }
                drawPath(pin, Brush.linearGradient(listOf(Color(0xFFFFCE75), gold, Color(0xFFE16A2D))))
                drawCircle(Color.White, w * .15f, Offset(center.x, h * .34f))
                drawCircle(green, w * .08f, Offset(center.x, h * .34f))
            }
            AgroGlyphType.SETTINGS -> {
                drawCircle(green.copy(alpha = .22f), w * .43f, center)
                drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFF92B7A1), Color(0xFF355F4B))), w * .31f, center)
                drawCircle(Color(0xFFFAFAF2), w * .14f, center)
                repeat(8) { i ->
                    rotate(i * 45f, center) {
                        drawRoundRect(green, Offset(center.x - 3f * u, h * .02f), androidx.compose.ui.geometry.Size(6f * u, 13f * u), CornerRadius(2f * u))
                    }
                }
            }
            AgroGlyphType.AI, AgroGlyphType.MIX, AgroGlyphType.SHOP, AgroGlyphType.BACKUP, AgroGlyphType.LANGUAGE -> {
                val base = when (type) {
                    AgroGlyphType.AI -> Color(0xFF6B8CF5)
                    AgroGlyphType.MIX -> Color(0xFF29A9A0)
                    AgroGlyphType.SHOP -> Color(0xFFFFA64D)
                    AgroGlyphType.BACKUP -> Color(0xFF45A66C)
                    else -> Color(0xFF4A9FB0)
                }
                drawRoundRect(shadow, Offset(w * .14f, h * .16f), androidx.compose.ui.geometry.Size(w * .74f, h * .74f), CornerRadius(11f * u))
                drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = .88f), base, base.copy(red = (base.red * .70f).coerceAtLeast(0f)))), Offset(w * .10f, h * .12f), androidx.compose.ui.geometry.Size(w * .74f, h * .74f), CornerRadius(11f * u))
                drawCircle(Color.White.copy(alpha = .78f), w * .09f, Offset(w * .38f, h * .38f))
                drawCircle(Color.White.copy(alpha = .54f), w * .045f, Offset(w * .65f, h * .62f))
            }
        }
    }
}

@Composable
fun AgroWordmark(arabic: Boolean, modifier: Modifier = Modifier) {
    val label = if (arabic) "مزرعتي" else "AgroPlan"
    val accent = when (LocalUiSettings.current.experienceMode) {
        VisualExperienceMode.NEON_GARDEN -> Color(0xFF4CE0B1)
        VisualExperienceMode.WARM_HARVEST -> Color(0xFFD18A3B)
        VisualExperienceMode.LIVE_SKY -> Color(0xFF56A8C4)
        else -> Color(0xFFF28C28)
    }
    val styled: AnnotatedString = buildAnnotatedString {
        append(label)
        addStyle(
            SpanStyle(color = accent, fontWeight = FontWeight.ExtraBold),
            0,
            1
        )
    }
    androidx.compose.foundation.layout.Row(
        modifier,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        AgroGlyph(AgroGlyphType.CROP, iconSize = 28.dp)
        androidx.compose.material3.Text(styled, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun experienceCardShape(defaultCorner: Dp = 20.dp): RoundedCornerShape {
    val scale = when (LocalUiSettings.current.experienceMode) {
        VisualExperienceMode.STANDARD -> .8f
        VisualExperienceMode.FOUR_SEASONS -> 1.4f
        VisualExperienceMode.LIVE_SKY -> 1.15f
        VisualExperienceMode.AERIAL_FARM -> .6f
        VisualExperienceMode.NEON_GARDEN -> .95f
        VisualExperienceMode.WARM_HARVEST -> .5f
    }
    return RoundedCornerShape((defaultCorner.value * scale).dp)
}

fun experienceShapes(mode: VisualExperienceMode): Shapes = when (mode) {
    VisualExperienceMode.STANDARD -> Shapes(
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp)
    )
    VisualExperienceMode.FOUR_SEASONS -> Shapes(
        small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(28.dp),
        large = RoundedCornerShape(36.dp)
    )
    VisualExperienceMode.LIVE_SKY -> Shapes(
        small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(30.dp)
    )
    VisualExperienceMode.AERIAL_FARM -> Shapes(
        small = RoundedCornerShape(6.dp),
        medium = RoundedCornerShape(10.dp),
        large = RoundedCornerShape(14.dp)
    )
    VisualExperienceMode.NEON_GARDEN -> Shapes(
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(18.dp),
        large = RoundedCornerShape(24.dp)
    )
    VisualExperienceMode.WARM_HARVEST -> Shapes(
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(18.dp)
    )
}

fun androidx.compose.ui.graphics.drawscope.DrawScope.drawExperienceScene(
    mode: VisualExperienceMode,
    season: FarmSeason,
    phase: Float,
    night: Boolean,
    darkTheme: Boolean,
    baseColor: Color
) {
    val width = size.width
    val height = size.height
    val colors = when (mode) {
        VisualExperienceMode.STANDARD -> listOf(baseColor, baseColor)
        VisualExperienceMode.FOUR_SEASONS -> when (season) {
            FarmSeason.SPRING -> if (darkTheme) listOf(Color(0xFF23372F), Color(0xFF293C36)) else listOf(Color(0xFFF6F1F3), Color(0xFFDCEBD7))
            FarmSeason.SUMMER -> if (darkTheme) listOf(Color(0xFF183B32), Color(0xFF344A37)) else listOf(Color(0xFFDFF4EC), Color(0xFFF8E8BE))
            FarmSeason.AUTUMN -> if (darkTheme) listOf(Color(0xFF3A2A21), Color(0xFF4A3327)) else listOf(Color(0xFFF8E7CE), Color(0xFFDBC49A))
            FarmSeason.WINTER -> if (darkTheme) listOf(Color(0xFF263642), Color(0xFF34434B)) else listOf(Color(0xFFCFDDE6), Color(0xFFE8EDF0))
        }
        VisualExperienceMode.LIVE_SKY -> when {
            night && darkTheme -> listOf(Color(0xFF16233C), Color(0xFF3D4F68))
            darkTheme -> listOf(Color(0xFF2A5360), Color(0xFF325A45))
            else -> listOf(Color(0xFFF5B4A5), Color(0xFFB5DFE7))
        }
        VisualExperienceMode.AERIAL_FARM -> if (darkTheme) listOf(Color(0xFF233328), Color(0xFF304332)) else listOf(Color(0xFFE2F0D9), Color(0xFFC5DFBE))
        VisualExperienceMode.NEON_GARDEN -> if (darkTheme) listOf(Color(0xFF071A1B), Color(0xFF102D2B)) else listOf(Color(0xFFE5F8F2), Color(0xFFD2EEE5))
        VisualExperienceMode.WARM_HARVEST -> if (darkTheme) listOf(Color(0xFF3E2E23), Color(0xFF4E392D)) else listOf(Color(0xFFFFF1D6), Color(0xFFE9C6A3))
    }
    drawRect(Brush.verticalGradient(colors, endY = height))
    when (mode) {
        VisualExperienceMode.FOUR_SEASONS -> {
            val trunk = if (season == FarmSeason.WINTER) Color(0xFF778792) else Color(0xFF77533B)
            val crown = when (season) {
                FarmSeason.SPRING -> Color(0xFFE9AFC5)
                FarmSeason.SUMMER -> Color(0xFF4FA566)
                FarmSeason.AUTUMN -> Color(0xFFD88942)
                FarmSeason.WINTER -> Color(0xFF9AA8B2)
            }
            drawLine(trunk.copy(alpha = .35f), Offset(width * .79f, height * .43f), Offset(width * .80f, height * .76f), width * .012f)
            listOf(.62f to .43f, .78f to .34f, .91f to .45f, .73f to .52f, .86f to .55f).forEachIndexed { index, (x, y) ->
                drawCircle(crown.copy(alpha = .14f), width * (.09f + .02f * sin(phase * 3 + index)), Offset(width * x, height * y))
            }
            if (season == FarmSeason.AUTUMN || season == FarmSeason.SPRING) {
                repeat(7) { i ->
                    val x = width * ((.55f + i * .065f + phase * .025f) % 1f)
                    val y = height * ((.48f + (phase + i * .17f) % 1f * .3f))
                    drawCircle(crown.copy(alpha = .62f), width * .008f, Offset(x, y))
                }
            }
            if (season == FarmSeason.WINTER) {
                repeat(9) { i ->
                    val x = width * ((i + .4f) / 10f)
                    drawLine(Color.White.copy(alpha = .25f), Offset(x, height * .56f), Offset(x - 6f, height * .62f), width * .0018f)
                }
            }
        }
        VisualExperienceMode.LIVE_SKY -> {
            repeat(3) { i ->
                val x = width * ((.16f + i * .37f + phase * .06f) % 1.15f)
                drawCircle(Color.White.copy(alpha = .09f), width * (.10f + i * .015f), Offset(x, height * (.18f + i * .11f)))
                drawCircle(Color.White.copy(alpha = .08f), width * .07f, Offset(x + width * .06f, height * (.17f + i * .11f)))
            }
        }
        VisualExperienceMode.AERIAL_FARM -> {
            repeat(9) { i ->
                val path = Path().apply {
                    moveTo(-width * .1f, height * (.18f + i * .09f))
                    cubicTo(width * .23f, height * (.02f + i * .09f), width * .67f, height * (.36f + i * .08f), width * 1.1f, height * (.12f + i * .09f))
                }
                drawPath(path, Color(0xFF438252).copy(alpha = .13f), style = Stroke(width * .0025f))
            }
        }
        VisualExperienceMode.NEON_GARDEN -> {
            val neon = if (darkTheme) Color(0xFF26E6B0) else Color(0xFF31896D)
            drawCircle(neon.copy(alpha = .09f), width * .34f, Offset(width * .88f, height * .18f))
            repeat(5) { i ->
                val path = Path().apply {
                    moveTo(width * (.83f + i * .025f), height * .73f)
                    cubicTo(width * (.66f + i * .04f), height * .48f, width * (.98f - i * .025f), height * .41f, width * (.84f + i * .025f), height * .16f)
                }
                drawPath(path, neon.copy(alpha = .22f), style = Stroke(width * .003f))
            }
        }
        VisualExperienceMode.WARM_HARVEST -> {
            repeat(3) { i ->
                val y = height * (.78f + i * .06f)
                drawOval(Color(0xFFD58B52).copy(alpha = .10f), Offset(-width * .1f, y), androidx.compose.ui.geometry.Size(width * 1.2f, height * .2f))
            }
        }
        VisualExperienceMode.STANDARD -> Unit
    }
}
