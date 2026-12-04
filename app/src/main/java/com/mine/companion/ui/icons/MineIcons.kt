// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.icons

import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Duotone
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Check as BoldCheck
import com.adamglin.phosphoricons.duotone.Alarm as DuotoneAlarm
import com.adamglin.phosphoricons.duotone.BellSimple as DuotoneBellSimple
import com.adamglin.phosphoricons.duotone.CheckCircle as DuotoneCheckCircle
import com.adamglin.phosphoricons.duotone.Coffee as DuotoneCoffee
import com.adamglin.phosphoricons.duotone.Flame as DuotoneFlame
import com.adamglin.phosphoricons.duotone.LockKey as DuotoneLockKey
import com.adamglin.phosphoricons.duotone.PushPin as DuotonePushPin
import com.adamglin.phosphoricons.fill.Play as FillPlay
import com.adamglin.phosphoricons.fill.PushPin as FillPushPin
import com.adamglin.phosphoricons.fill.Square as FillSquare
import com.adamglin.phosphoricons.regular.Alarm
import com.adamglin.phosphoricons.regular.ArrowBendUpLeft
import com.adamglin.phosphoricons.regular.ArrowCounterClockwise
import com.adamglin.phosphoricons.regular.ArrowRight
import com.adamglin.phosphoricons.regular.ArrowUp
import com.adamglin.phosphoricons.regular.ArrowUpRight
import com.adamglin.phosphoricons.regular.ArrowsClockwise
import com.adamglin.phosphoricons.regular.Bell
import com.adamglin.phosphoricons.regular.BellRinging
import com.adamglin.phosphoricons.regular.BellSlash
import com.adamglin.phosphoricons.regular.Brain
import com.adamglin.phosphoricons.regular.Broadcast
import com.adamglin.phosphoricons.regular.CalendarDots
import com.adamglin.phosphoricons.regular.CaretDown
import com.adamglin.phosphoricons.regular.CaretLeft
import com.adamglin.phosphoricons.regular.CaretRight
import com.adamglin.phosphoricons.regular.CaretUp
import com.adamglin.phosphoricons.regular.ChartBar
import com.adamglin.phosphoricons.regular.Chat
import com.adamglin.phosphoricons.regular.Check
import com.adamglin.phosphoricons.regular.CircleNotch
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.ClockCounterClockwise
import com.adamglin.phosphoricons.regular.Coffee
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.Cpu
import com.adamglin.phosphoricons.regular.DeviceMobile
import com.adamglin.phosphoricons.regular.DownloadSimple
import com.adamglin.phosphoricons.regular.Eye
import com.adamglin.phosphoricons.regular.Faders
import com.adamglin.phosphoricons.regular.Feather
import com.adamglin.phosphoricons.regular.GitMerge
import com.adamglin.phosphoricons.regular.Globe
import com.adamglin.phosphoricons.regular.GlobeHemisphereWest
import com.adamglin.phosphoricons.regular.Headphones
import com.adamglin.phosphoricons.regular.House
import com.adamglin.phosphoricons.regular.Info
import com.adamglin.phosphoricons.regular.Lightning
import com.adamglin.phosphoricons.regular.Link
import com.adamglin.phosphoricons.regular.List as ListMenu
import com.adamglin.phosphoricons.regular.Lock
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.MapPin
import com.adamglin.phosphoricons.regular.Microphone
import com.adamglin.phosphoricons.regular.MoonStars
import com.adamglin.phosphoricons.regular.NavigationArrow
import com.adamglin.phosphoricons.regular.Notebook
import com.adamglin.phosphoricons.regular.PaperPlaneRight
import com.adamglin.phosphoricons.regular.Pause
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.Phone
import com.adamglin.phosphoricons.regular.Play
import com.adamglin.phosphoricons.regular.Plus
import com.adamglin.phosphoricons.regular.PushPin
import com.adamglin.phosphoricons.regular.Shield
import com.adamglin.phosphoricons.regular.SlidersHorizontal
import com.adamglin.phosphoricons.regular.Sparkle
import com.adamglin.phosphoricons.regular.SpeakerHigh
import com.adamglin.phosphoricons.regular.Square
import com.adamglin.phosphoricons.regular.SquaresFour
import com.adamglin.phosphoricons.regular.Sun
import com.adamglin.phosphoricons.regular.SunDim
import com.adamglin.phosphoricons.regular.SunHorizon
import com.adamglin.phosphoricons.regular.Target
import com.adamglin.phosphoricons.regular.Trash
import com.adamglin.phosphoricons.regular.Tray
import com.adamglin.phosphoricons.regular.UploadSimple
import com.adamglin.phosphoricons.regular.User
import com.adamglin.phosphoricons.regular.UserCheck
import com.adamglin.phosphoricons.regular.Warning
import com.adamglin.phosphoricons.regular.Waveform
import com.adamglin.phosphoricons.regular.WifiHigh
import com.adamglin.phosphoricons.regular.X
import com.mine.companion.ui.theme.Hex
import com.mine.companion.ui.theme.MineMotion

/**
 * Curated Phosphor Icons catalog for Mine's editorial aesthetic (`com.adamglin:phosphor-icon`).
 * Uses Regular (1.5px optical weight) for controls and navigation, Bold for active checkmarks,
 * Fill for solid toggled controls, and Duotone for signature semantic badges.
 */
object Phosphor {
    val Check: ImageVector get() = PhosphorIcons.Regular.Check
    val CheckBold: ImageVector get() = PhosphorIcons.Bold.BoldCheck
    val Close: ImageVector get() = PhosphorIcons.Regular.X
    val Plus: ImageVector get() = PhosphorIcons.Regular.Plus
    val ArrowUp: ImageVector get() = PhosphorIcons.Regular.ArrowUp
    val ArrowRight: ImageVector get() = PhosphorIcons.Regular.ArrowRight
    val ArrowUpRight: ImageVector get() = PhosphorIcons.Regular.ArrowUpRight
    val Reply: ImageVector get() = PhosphorIcons.Regular.ArrowBendUpLeft
    val CaretLeft: ImageVector get() = PhosphorIcons.Regular.CaretLeft
    val CaretRight: ImageVector get() = PhosphorIcons.Regular.CaretRight
    val CaretDown: ImageVector get() = PhosphorIcons.Regular.CaretDown
    val CaretUp: ImageVector get() = PhosphorIcons.Regular.CaretUp
    val Menu: ImageVector get() = PhosphorIcons.Regular.ListMenu
    val Sliders: ImageVector get() = PhosphorIcons.Regular.SlidersHorizontal
    val Faders: ImageVector get() = PhosphorIcons.Regular.Faders
    val Grid: ImageVector get() = PhosphorIcons.Regular.SquaresFour
    val Undo: ImageVector get() = PhosphorIcons.Regular.ArrowCounterClockwise
    val Refresh: ImageVector get() = PhosphorIcons.Regular.ArrowsClockwise
    val History: ImageVector get() = PhosphorIcons.Regular.ClockCounterClockwise
    val Broadcast: ImageVector get() = PhosphorIcons.Regular.Broadcast
    val Bell: ImageVector get() = PhosphorIcons.Regular.Bell
    val BellRinging: ImageVector get() = PhosphorIcons.Regular.BellRinging
    val BellOff: ImageVector get() = PhosphorIcons.Regular.BellSlash
    val Inbox: ImageVector get() = PhosphorIcons.Regular.Tray
    val Notebook: ImageVector get() = PhosphorIcons.Regular.Notebook
    val Alarm: ImageVector get() = PhosphorIcons.Regular.Alarm
    val Calendar: ImageVector get() = PhosphorIcons.Regular.CalendarDots
    val Merge: ImageVector get() = PhosphorIcons.Regular.GitMerge
    val Brain: ImageVector get() = PhosphorIcons.Regular.Brain
    val User: ImageVector get() = PhosphorIcons.Regular.User
    val UserCheck: ImageVector get() = PhosphorIcons.Regular.UserCheck
    val Home: ImageVector get() = PhosphorIcons.Regular.House
    val Feather: ImageVector get() = PhosphorIcons.Regular.Feather
    val Waveform: ImageVector get() = PhosphorIcons.Regular.Waveform
    val MapPin: ImageVector get() = PhosphorIcons.Regular.MapPin
    val ChartBar: ImageVector get() = PhosphorIcons.Regular.ChartBar
    val Sparkle: ImageVector get() = PhosphorIcons.Regular.Sparkle
    val Send: ImageVector get() = PhosphorIcons.Regular.PaperPlaneRight
    val Spinner: ImageVector get() = PhosphorIcons.Regular.CircleNotch
    val Copy: ImageVector get() = PhosphorIcons.Regular.Copy
    val Globe: ImageVector get() = PhosphorIcons.Regular.Globe
    val Pause: ImageVector get() = PhosphorIcons.Regular.Pause
    val Play: ImageVector get() = PhosphorIcons.Regular.Play
    val PlayFill: ImageVector get() = PhosphorIcons.Fill.FillPlay
    val Stop: ImageVector get() = PhosphorIcons.Regular.Square
    val StopFill: ImageVector get() = PhosphorIcons.Fill.FillSquare
    val Eye: ImageVector get() = PhosphorIcons.Regular.Eye
    val Clock: ImageVector get() = PhosphorIcons.Regular.Clock
    val Search: ImageVector get() = PhosphorIcons.Regular.MagnifyingGlass
    val Pin: ImageVector get() = PhosphorIcons.Regular.PushPin
    val PinFill: ImageVector get() = PhosphorIcons.Fill.FillPushPin
    val MoonStars: ImageVector get() = PhosphorIcons.Regular.MoonStars
    val Sun: ImageVector get() = PhosphorIcons.Regular.Sun
    val Sunrise: ImageVector get() = PhosphorIcons.Regular.SunHorizon
    val Sunset: ImageVector get() = PhosphorIcons.Regular.SunDim
    val Phone: ImageVector get() = PhosphorIcons.Regular.Phone
    val Target: ImageVector get() = PhosphorIcons.Regular.Target
    val Coffee: ImageVector get() = PhosphorIcons.Regular.Coffee
    val Pencil: ImageVector get() = PhosphorIcons.Regular.PencilSimple
    val Wifi: ImageVector get() = PhosphorIcons.Regular.WifiHigh
    val Speaker: ImageVector get() = PhosphorIcons.Regular.SpeakerHigh
    val Mic: ImageVector get() = PhosphorIcons.Regular.Microphone
    val Headphones: ImageVector get() = PhosphorIcons.Regular.Headphones
    val Lock: ImageVector get() = PhosphorIcons.Regular.Lock
    val Shield: ImageVector get() = PhosphorIcons.Regular.Shield
    val Trash: ImageVector get() = PhosphorIcons.Regular.Trash
    val Download: ImageVector get() = PhosphorIcons.Regular.DownloadSimple
    val Upload: ImageVector get() = PhosphorIcons.Regular.UploadSimple
    val Chat: ImageVector get() = PhosphorIcons.Regular.Chat
    val Cpu: ImageVector get() = PhosphorIcons.Regular.Cpu
    val Lightning: ImageVector get() = PhosphorIcons.Regular.Lightning
    val Warning: ImageVector get() = PhosphorIcons.Regular.Warning
    val Info: ImageVector get() = PhosphorIcons.Regular.Info
    val Mobile: ImageVector get() = PhosphorIcons.Regular.DeviceMobile
    val Link: ImageVector get() = PhosphorIcons.Regular.Link
}

/** Renders any Phosphor [ImageVector] at [size] tinted cleanly with [tint]. */
@Composable
fun MineIcon(
    icon: ImageVector,
    size: Dp,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val filter = remember(tint) { ColorFilter.tint(tint) }
    Image(
        imageVector = icon,
        contentDescription = contentDescription,
        colorFilter = filter,
        modifier = modifier.size(size),
    )
}

/* Signature semantic badges (Phosphor Duotone / Fill / Regular + animated wave & dashed beacon). */

@Composable
fun IconStreakFlame(size: Dp = 14.dp, tint: Color = Hex.Amber, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneFlame, size, tint, modifier)

@Composable
fun IconLocalVault(size: Dp = 14.dp, tint: Color = Hex.Gold, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneLockKey, size, tint, modifier)

@Composable
fun IconPinNeedle(size: Dp = 14.dp, tint: Color = Hex.Gold, filled: Boolean = false, modifier: Modifier = Modifier) =
    MineIcon(if (filled) PhosphorIcons.Duotone.DuotonePushPin else PhosphorIcons.Regular.PushPin, size, tint, modifier)

@Composable
fun IconDepartureVector(size: Dp = 14.dp, tint: Color = Hex.Moss, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Regular.NavigationArrow, size, tint, modifier)

@Composable
fun IconAlarmClock(size: Dp = 14.dp, tint: Color, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneAlarm, size, tint, modifier)

@Composable
fun IconGentleBell(size: Dp = 14.dp, tint: Color, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneBellSimple, size, tint, modifier)

@Composable
fun IconOrbitalGlobe(size: Dp = 15.dp, tint: Color, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Regular.GlobeHemisphereWest, size, tint, modifier)

@Composable
fun IconBreakVessel(size: Dp = 14.dp, tint: Color = Hex.Gold, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneCoffee, size, tint, modifier)

@Composable
fun IconLivingNote(size: Dp = 14.dp, tint: Color, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Regular.Notebook, size, tint, modifier)

@Composable
fun IconDeterministicCheck(size: Dp = 14.dp, tint: Color = Hex.Moss, modifier: Modifier = Modifier) =
    MineIcon(PhosphorIcons.Duotone.DuotoneCheckCircle, size, tint, modifier)

private val wavePath: Path = PathParser().parsePathString("M4 10V14M8 7V17M12 4V20M16 7V17M20 10V14").toPath()
private val beaconDash = PathEffect.dashPathEffect(floatArrayOf(3f, 3f), 0f)

/** Acoustic waveform bars; `active` adds a subtle breathing opacity pulse. */
@Composable
fun IconAcousticWave(size: Dp = 15.dp, tint: Color, active: Boolean = false, modifier: Modifier = Modifier) {
    val alpha = if (active) {
        val t = rememberInfiniteTransition(label = "wave-pulse")
        t.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = InfiniteRepeatableSpec(
                keyframes {
                    durationMillis = 2000
                    1f at 0 using MineMotion.Pulse
                    0.5f at 1000 using MineMotion.Pulse
                    1f at 2000
                },
                RepeatMode.Restart,
            ),
            label = "wave-alpha",
        )
    } else null
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(wavePath, tint.copy(alpha = tint.alpha * (alpha?.value ?: 1f)), style = Stroke(1.8f, cap = StrokeCap.Round))
        }
    }
}

/** Spatial beacon (context sensing chip): solid core + dashed 3/3 ring. */
@Composable
fun IconSpatialBeacon(size: Dp = 14.dp, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawCircle(tint, radius = 3f, center = Offset(12f, 12f))
            drawCircle(tint, radius = 7.5f, center = Offset(12f, 12f), style = Stroke(1.5f, pathEffect = beaconDash))
        }
    }
}
