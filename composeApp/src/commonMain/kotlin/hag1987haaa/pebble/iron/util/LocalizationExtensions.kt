package hag1987haaa.pebble.iron.util

import androidx.compose.runtime.Composable
import hag1987haaa.pebble.iron.Res
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.theme.IronColors
import org.jetbrains.compose.resources.stringResource

@Composable
fun ActivityType.getDisplayName(): String {
    return when (this) {
        ActivityType.RUNNING -> stringResource(Res.string.activity_running)
        ActivityType.WALKING -> stringResource(Res.string.activity_walking)
        ActivityType.CYCLING -> stringResource(Res.string.activity_cycling)
        ActivityType.HIKING -> stringResource(Res.string.activity_hiking)
        ActivityType.KAYAKING -> stringResource(Res.string.activity_kayaking)
        ActivityType.ROWING -> stringResource(Res.string.activity_rowing)
        ActivityType.OTHER -> stringResource(Res.string.activity_other)
        ActivityType.TRAIL_RUNNING -> stringResource(Res.string.activity_trail_running)
        ActivityType.MTB -> stringResource(Res.string.activity_mtb)
        ActivityType.DOWNHILL_SKIING -> stringResource(Res.string.activity_downhill_skiing)
        ActivityType.SKIING -> stringResource(Res.string.activity_skiing)
        ActivityType.SNOWBOARDING -> stringResource(Res.string.activity_snowboarding)
        ActivityType.SUP -> stringResource(Res.string.activity_sup)
        ActivityType.INLINE_SKATING -> stringResource(Res.string.activity_inline_skating)
        ActivityType.TREADMILL -> stringResource(Res.string.activity_treadmill)
        ActivityType.INDOOR_CYCLING -> stringResource(Res.string.activity_indoor_cycling)
        ActivityType.STRENGTH_TRAINING -> stringResource(Res.string.activity_strength_training)
        ActivityType.CLIMBING -> stringResource(Res.string.activity_climbing)
        ActivityType.BOULDERING -> stringResource(Res.string.activity_bouldering)
        ActivityType.HR_ONLY -> stringResource(Res.string.activity_hr_only)
    }
}

fun ActivityType.getPastelColor(): androidx.compose.ui.graphics.Color {
    val hex = when (this) {
        ActivityType.RUNNING -> IronColors.COLOR_RUNNING
        ActivityType.WALKING -> IronColors.COLOR_WALKING
        ActivityType.CYCLING -> IronColors.COLOR_CYCLING
        ActivityType.HIKING -> IronColors.COLOR_HIKING
        ActivityType.KAYAKING -> IronColors.COLOR_KAYAKING
        ActivityType.ROWING -> IronColors.COLOR_ROWING
        ActivityType.OTHER -> IronColors.COLOR_OTHER
        ActivityType.TRAIL_RUNNING -> IronColors.COLOR_TRAIL_RUNNING
        ActivityType.MTB -> IronColors.COLOR_MTB
        ActivityType.DOWNHILL_SKIING -> IronColors.COLOR_DOWNHILL_SKIING
        ActivityType.SKIING -> IronColors.COLOR_SKIING
        ActivityType.SNOWBOARDING -> IronColors.COLOR_SNOWBOARDING
        ActivityType.SUP -> IronColors.COLOR_SUP
        ActivityType.INLINE_SKATING -> IronColors.COLOR_INLINE_SKATING
        ActivityType.TREADMILL -> IronColors.COLOR_TREADMILL
        ActivityType.INDOOR_CYCLING -> IronColors.COLOR_INDOOR_CYCLING
        ActivityType.STRENGTH_TRAINING -> IronColors.COLOR_STRENGTH_TRAINING
        ActivityType.CLIMBING -> IronColors.COLOR_CLIMBING
        ActivityType.BOULDERING -> IronColors.COLOR_BOULDERING
        ActivityType.HR_ONLY -> IronColors.COLOR_OTHER
    }
    return androidx.compose.ui.graphics.Color(hex)
}

@Composable
fun getMonthName(month: Int): String {
    val res = when (month) {
        1 -> Res.string.history_month_1
        2 -> Res.string.history_month_2
        3 -> Res.string.history_month_3
        4 -> Res.string.history_month_4
        5 -> Res.string.history_month_5
        6 -> Res.string.history_month_6
        7 -> Res.string.history_month_7
        8 -> Res.string.history_month_8
        9 -> Res.string.history_month_9
        10 -> Res.string.history_month_10
        11 -> Res.string.history_month_11
        12 -> Res.string.history_month_12
        else -> return month.toString()
    }
    return stringResource(res)
}
