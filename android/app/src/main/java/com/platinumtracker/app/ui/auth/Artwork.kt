package com.platinumtracker.app.ui.auth

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.platinumtracker.app.ui.theme.*
import kotlin.random.Random

// Procedural placeholder panoramas. Each scene uses the same horizon at every card size.
@Composable
internal fun GameLandscape(appId: Int, modifier: Modifier) {
    val colors = gameAccents(appId, true)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val rng = Random(appId)
        val sun = Offset(w * .71f, h * .37f)
        val sky = colors.primary
        val light = colors.detail
        drawRect(Brush.radialGradient(listOf(light, sky, Ink), sun, w * .62f))
        drawCircle(light.copy(alpha = .26f), h * .29f, sun)
        drawCircle(White.copy(alpha = .87f), h * .215f, sun)
        repeat(30) {
            val x = rng.nextFloat() * w
            val y = rng.nextFloat() * h * .55f
            drawLine(White.copy(alpha = .18f), Offset(x, y), Offset(x + rng.nextFloat() * w * .24f, y), h * .006f)
        }
        repeat(4) { layer ->
            val ridge = Path().apply {
                moveTo(0f, h)
                for (i in 0..32) {
                    val y = .4f + .115f * layer + rng.nextFloat() * .15f -
                        kotlin.math.abs(i - 19) * .012f
                    lineTo(w * i / 32f, h * y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(ridge, Ink.copy(alpha = .23f + .2f * layer))
        }
        fun block(x: Float, y: Float, width: Float, height: Float) {
            drawRect(Ink, Offset(w * x, h * y), Size(w * width, h * height))
        }
        when (appId) {
            1145360 -> {
                // A ruined hilltop sanctuary against a solar disc.
                repeat(6) { i ->
                    val x = .535f + i * .041f
                    block(x, .36f, .014f, .31f)
                    block(x - .005f, .36f, .024f, .032f)
                    block(x - .004f, .60f, .022f, .04f)
                }
                drawPath(Path().apply {
                    moveTo(.51f * w, .36f * h)
                    lineTo(.643f * w, .215f * h)
                    lineTo(.777f * w, .36f * h)
                    close()
                }, Ink)
                block(.516f, .36f, .25f, .025f)
                repeat(6) { block(.51f - .016f * it, .635f + .035f * it, .26f + .032f * it, .036f) }
                for (x in listOf(.045f, .133f, .905f)) {
                    block(x, .05f, .045f, .95f)
                    block(x - .013f, 0f, .071f, .08f)
                    block(x - .025f, 0f, .095f, .045f)
                }
            }
            620 -> {
                repeat(3) { i ->
                    val center = Offset(w * (.53f + .13f * i), .49f * h)
                    drawCircle(Ink, .31f * h, center, style = Stroke(.055f * h))
                    drawCircle(if (i == 1) light else sky, .30f * h, center, style = Stroke(.013f * h))
                }
            }
            else -> {
                repeat(32) {
                    val x = rng.nextFloat() * w
                    val base = h * (.65f + .3f * rng.nextFloat())
                    val height = (.12f + .45f * rng.nextFloat()) * h
                    repeat(3) { branch ->
                        val y = base - branch * height * .21f
                        val radius = (.23f - .04f * branch) * height
                        drawPath(Path().apply {
                            moveTo(x - radius, y); lineTo(x, y - .58f * height)
                            lineTo(x + radius, y); close()
                        }, Ink)
                    }
                }
            }
        }
        repeat(55) {
            drawCircle(light.copy(alpha = .8f), h * (.002f + rng.nextFloat() * .004f),
                Offset(rng.nextFloat() * w, rng.nextFloat() * h))
        }
        drawRect(Brush.horizontalGradient(listOf(Ink.copy(alpha = .58f), Ink.copy(alpha = 0f))))
        drawRect(Brush.verticalGradient(0f to Ink.copy(alpha = 0f), .45f to Ink.copy(alpha = .05f),
            .8f to Ink.copy(alpha = .83f), 1f to Ink))
    }
}

// Original geometric landscape. Decorative only, with no external assets.
@Composable
internal fun Vista(modifier: Modifier) {
    val accent = LocalGameAccents.current
    val base = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val star = Offset(w * .68f, h * .44f)
        drawRect(Brush.radialGradient(listOf(accent.detail, accent.primary, base), star, w * .67f))
        drawCircle(accent.detail, h * .29f, star)
        repeat(3) { drawCircle(base.copy(alpha = .4f), h * (.31f + it * .055f), star, style = androidx.compose.ui.graphics.drawscope.Stroke(h * .006f)) }
        repeat(34) { i ->
            drawCircle(accent.onPrimary, h * .006f, Offset(w * ((i * 43) % 97) / 97, h * ((i * 17) % 41) / 70))
        }
        listOf(
            listOf(.34f, .52f, .22f, .57f, .31f, .62f, .48f, .69f, .4f),
            listOf(.64f, .39f, .72f, .54f, .79f, .73f, .59f, .82f, .56f),
            listOf(.55f, .69f, .58f, .83f, .76f, .9f, .78f, .67f, .49f),
        ).forEachIndexed { index, heights ->
            val ridge = Path().apply {
                moveTo(0f, h)
                heights.forEachIndexed { i, y -> lineTo(w * i / heights.lastIndex, h * y) }
                lineTo(w, h)
                close()
            }
            drawPath(ridge, base.copy(alpha = .35f + .3f * index))
        }
    }
}
