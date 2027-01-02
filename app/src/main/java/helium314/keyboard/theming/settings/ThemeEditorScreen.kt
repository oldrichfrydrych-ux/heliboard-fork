// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import helium314.keyboard.latin.utils.getStringResourceOrName
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.KbThemeFile
import helium314.keyboard.theming.RoundedStyle
import helium314.keyboard.theming.ShippedThemes
import helium314.keyboard.theming.ThemeContrast
import helium314.keyboard.theming.ThemeDrawables
import helium314.keyboard.theming.ThemeSlots
import helium314.keyboard.theming.ThemeStore
import helium314.keyboard.appprofile.AppProfile
import helium314.keyboard.theming.motion.MotionProfile
import helium314.keyboard.theming.motion.MotionSpec
import helium314.keyboard.theming.motion.PressedShape
import java.util.Calendar

/**
 * Edits the non-colour half of a theme: the shape and typography tokens, the day/night mode and
 * its schedule, with a live preview of the slot being edited.
 *
 * Colours stay in the existing Colors screen, which already does them well. This screen says
 * which theme each slot holds and edits the tokens upstream has no home for.
 *
 * The controls are plain Compose rather than upstream's `SliderPreference` and `SwitchPreference`,
 * because those read and write a preference *key* while these tokens live in [ThemeStore] under a
 * theme name.
 */
@Composable
fun ThemeEditorScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()

    // Presets are seeded here rather than at app startup: seeding in App.onCreate runs in a
    // background coroutine and races every reader of the theme store. This is the first place
    // they are ever shown, and seedIfNeeded is idempotent.
    remember { ShippedThemes.seedIfNeeded(ctx) }

    // saveable, not just remembered: the save-as-file picker is an activity, and if the process is
    // killed behind it this would otherwise come back re-initialised, so the file the user named
    // after one slot's theme would receive the other one's
    var editingNight by rememberSaveable { mutableStateOf(ThemeSlots.isNight(ctx)) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val slotKey = if (editingNight) Settings.PREF_THEME_COLORS_NIGHT else Settings.PREF_THEME_COLORS
    val themeName = remember(refreshKey, editingNight) {
        prefs.getString(slotKey, if (editingNight) Defaults.PREF_THEME_COLORS_NIGHT else Defaults.PREF_THEME_COLORS)!!
    }
    val theme = remember(refreshKey, editingNight) { ThemeStore.get(ctx, themeName) ?: KbTheme() }

    fun save(updated: KbTheme) {
        ThemeStore.put(ctx, themeName, updated)
        // Without this the live keyboard keeps the Colors object and the key background it
        // captured when its view was inflated, so a radius change never appears and a mode
        // change does not swap colours. Every comparable upstream control does the same.
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        refreshKey++
    }

    /** A theme's label and hint scale can only take effect while the matching global preference
     *  is absent: `SliderPreference` always writes its key on confirm and only removes it via its
     *  Default button, so a user who has ever touched Label size would otherwise find the theme's
     *  value silently inert. Setting it here means the theme wins, which is what the user just
     *  asked for by moving this slider. */
    fun clearGlobalFontOverride(key: String) {
        if (prefs.contains(key)) prefs.edit().remove(key).apply()
    }

    // Resolved the same way the picker's thumbnails are, through KeyboardTheme.getThemeColors, so
    // the two never disagree about what a name looks like -- and so a built-in slot shows its real
    // colours here instead of a derivation of its own.
    val colorsOf = remember(refreshKey, editingNight) { themePreviewColors(ctx, themeName, editingNight) }

    val labelOnKey = remember(colorsOf) {
        colorsOf?.let { ThemeContrast.ratio(it.label.toArgb(), it.key.toArgb()) } ?: ThemeContrast.MIN_RATIO
    }

    val style = RoundedStyle.style(ctx, themeName, prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE)!!)
    val borders = RoundedStyle.borders(ctx, themeName, prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, Defaults.PREF_THEME_KEY_BORDERS))

    // A slot can hold one of upstream's built-in colour themes -- and does by default, since
    // PREF_THEME_COLORS starts as "light". Those cannot be edited here: their colours are derived
    // rather than stored, so the preview would show a derivation instead of what the keyboard
    // draws (badly wrong for Material You), the contrast warning would fire on colours the user
    // cannot change from this screen, and a bundle written against a built-in name could never be
    // deleted, because the picker gives built-ins no Delete.
    val isBuiltIn = themeName in KeyboardTheme.getAvailableDefaultColors(prefs, editingNight)
    val editable = !isBuiltIn
    val radiusSupported = editable && ThemeDrawables.supportsRadius(style, borders)

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_screen_theming),
        settings = emptyList(),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            colorsOf?.let { ThemePreview(it, theme, Modifier.fillMaxWidth()) }

            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                FilterChip(
                    selected = !editingNight,
                    onClick = { editingNight = false },
                    label = { Text(stringResource(R.string.theming_slot_light)) },
                    modifier = Modifier.padding(end = 8.dp),
                )
                FilterChip(
                    selected = editingNight,
                    onClick = { editingNight = true },
                    label = { Text(stringResource(R.string.theming_slot_dark)) },
                )
            }
            Text(
                stringResource(R.string.theming_editing_theme, themeName.getStringResourceOrName("theme_name_", ctx)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            if (isBuiltIn) {
                Text(
                    stringResource(R.string.theming_builtin_not_editable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            } else if (labelOnKey < ThemeContrast.MIN_RATIO) {
                // only ever on the theme being edited: a built-in's colours are derived with
                // isGoodContrast, so a WCAG warning there would contradict the derivation
                Text(
                    stringResource(R.string.theming_contrast_warning, "%.1f".format(labelOnKey)),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            PreferenceCategory(stringResource(R.string.theming_category_shape))
            TokenSlider(
                label = stringResource(R.string.theming_key_radius),
                value = theme.shape.keyRadiusDp ?: 8f,
                range = 0f..24f,
                enabled = radiusSupported,
                disabledNote = stringResource(R.string.theming_key_radius_unsupported),
                format = { "%.0f dp".format(it) },
            ) { save(theme.copy(shape = theme.shape.copy(keyRadiusDp = it))) }
            TokenSlider(
                label = stringResource(R.string.theming_key_gap),
                value = theme.shape.keyGapScale ?: 1f,
                range = 0.5f..2f,
                enabled = editable,
                format = { "%.2f ×".format(it) },
            ) { save(theme.copy(shape = theme.shape.copy(keyGapScale = it))) }
            TokenSlider(
                label = stringResource(R.string.theming_keyboard_height),
                value = theme.shape.keyboardHeightScale ?: 1f,
                range = 0.5f..1.5f,
                enabled = editable,
                format = { "%.2f ×".format(it) },
            ) { save(theme.copy(shape = theme.shape.copy(keyboardHeightScale = it))) }

            PreferenceCategory(stringResource(R.string.theming_category_typography))
            TokenSlider(
                label = stringResource(R.string.theming_label_size),
                value = theme.typography.labelScale ?: 1f,
                range = 0.7f..1.5f,
                enabled = editable,
                format = { "%.2f ×".format(it) },
            ) {
                clearGlobalFontOverride(Settings.PREF_FONT_SCALE)
                save(theme.copy(typography = theme.typography.copy(labelScale = it)))
            }
            TokenSlider(
                label = stringResource(R.string.theming_hint_size),
                value = theme.typography.hintScale ?: 1f,
                range = 0.7f..1.5f,
                enabled = editable,
                format = { "%.2f ×".format(it) },
            ) {
                clearGlobalFontOverride(Settings.PREF_HINT_FONT_SCALE)
                save(theme.copy(typography = theme.typography.copy(hintScale = it)))
            }
            TokenSwitch(
                label = stringResource(R.string.theming_hint_centered),
                note = stringResource(R.string.theming_hint_centered_note),
                checked = theme.typography.hintCentered != false,
                enabled = editable,
            ) { save(theme.copy(typography = theme.typography.copy(hintCentered = it))) }
            TokenSwitch(
                label = stringResource(R.string.theming_label_bold),
                note = stringResource(R.string.theming_label_bold_note),
                checked = theme.typography.labelBold == true,
                enabled = editable,
            ) {
                // Off writes null, not false: false means "force the normal weight", which would
                // override a style whose own keyTypeface is bold (Holo's is) with no way back from
                // this screen. An explicit false only arrives from an imported .kbtheme.
                save(theme.copy(typography = theme.typography.copy(labelBold = if (it) true else null)))
            }

            PreferenceCategory(stringResource(R.string.theming_category_motion))
            Text(
                stringResource(R.string.theming_motion_profile),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            val currentProfile = MotionSpec.profileOf(theme.motion.profile)
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                MotionProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = currentProfile == profile,
                        enabled = editable,
                        onClick = {
                            save(theme.copy(motion = theme.motion.copy(profile = profile.stored())))
                        },
                        label = { Text(motionProfileLabel(profile)) },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            TokenSlider(
                label = stringResource(R.string.theming_motion_speed),
                value = theme.motion.durationMultiplier ?: 1f,
                range = MotionSpec.MIN_MULTIPLIER..MotionSpec.MAX_MULTIPLIER,
                enabled = editable,
                format = { "%.2f ×".format(it) },
            ) { save(theme.copy(motion = theme.motion.copy(durationMultiplier = it))) }
            // the shape is animated from the theme's own radius, so there has to be one
            val shapeSupported = radiusSupported && theme.shape.keyRadiusDp != null
            Text(
                stringResource(R.string.theming_pressed_shape),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                PressedShape.entries.forEach { shape ->
                    FilterChip(
                        selected = theme.feedback.pressedRadiusDp == shape.radiusDp,
                        enabled = shapeSupported,
                        onClick = {
                            save(theme.copy(feedback = theme.feedback.copy(pressedRadiusDp = shape.radiusDp)))
                        },
                        label = { Text(pressedShapeLabel(shape)) },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            if (!shapeSupported) {
                Text(
                    stringResource(
                        if (radiusSupported) R.string.theming_pressed_shape_needs_radius
                        else R.string.theming_key_radius_unsupported
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            val noLight = stringResource(R.string.theming_touch_light_off)
            TokenSlider(
                label = stringResource(R.string.theming_touch_light),
                value = theme.feedback.lightStrength ?: 0f,
                range = 0f..0.5f,
                enabled = radiusSupported, // the note right above says why not
                format = { if (it < 0.01f) noLight else "%.0f %%".format(it * 100) },
            ) { save(theme.copy(feedback = theme.feedback.copy(lightStrength = it.takeIf { it >= 0.01f }))) }

            PreferenceCategory(stringResource(R.string.theming_category_mode))
            ThemeSlots.Mode.entries.forEach { mode ->
                var current by remember(refreshKey) { mutableStateOf(ThemeSlots.mode(ctx)) }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    FilterChip(
                        selected = current == mode,
                        onClick = { ThemeSlots.setMode(ctx, mode); KeyboardSwitcher.getInstance().setThemeNeedsReload(); current = mode; refreshKey++ },
                        label = { Text(modeLabel(mode)) },
                    )
                }
            }

            // The two ends of the night window, only where they mean anything. Both are stored as
            // minutes since midnight and shown in the phone's own time format.
            if (remember(refreshKey) { ThemeSlots.mode(ctx) } == ThemeSlots.Mode.SCHEDULE) {
                val (from, to) = remember(refreshKey) { ThemeSlots.schedule(ctx) }
                // null = no dialog, true = editing the window's start, false = its end
                var editing by rememberSaveable { mutableStateOf<Boolean?>(null) }
                ScheduleRow(stringResource(R.string.theming_schedule_from), timeOfDay(ctx, from)) { editing = true }
                ScheduleRow(stringResource(R.string.theming_schedule_to), timeOfDay(ctx, to)) { editing = false }
                // Read at composition and after each save, so it does not tick over on its own
                // while the screen sits open. The moment that matters is right after setting a
                // time, and there it is correct.
                val night = remember(refreshKey) { ThemeSlots.isNight(ctx) }
                Text(
                    stringResource(
                        when {
                            from == to -> R.string.theming_schedule_empty
                            night -> R.string.theming_schedule_active_night
                            else -> R.string.theming_schedule_active_day
                        }
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                val editingStart = editing
                if (editingStart != null) {
                    TimeOfDayDialog(
                        title = stringResource(
                            if (editingStart) R.string.theming_schedule_from else R.string.theming_schedule_to
                        ),
                        initialMinutes = if (editingStart) from else to,
                        onDismissRequest = { editing = null },
                    ) { minutes ->
                        if (editingStart) ThemeSlots.setSchedule(ctx, minutes, to)
                        else ThemeSlots.setSchedule(ctx, from, minutes)
                        KeyboardSwitcher.getInstance().setThemeNeedsReload()
                        editing = null
                        refreshKey++
                    }
                }
            }

            // Apps with a profile of their own, themes included. Below the mode, because it is the same question one
            // level down: which theme each slot names, here for one app instead of everywhere.
            // Tactus: a screen now, not a dialog, so the search box can find it.
            val configuredApps = remember(refreshKey) { AppProfile.configuredApps(prefs).size }
            ScheduleRow(
                stringResource(R.string.theming_per_app),
                "$configuredApps",
            ) { SettingsDestination.navigateTo(SettingsDestination.AppThemes) }

            PreferenceCategory(stringResource(R.string.theming_category_share))
            val copied = stringResource(R.string.theming_export_copied)
            val saved = stringResource(R.string.theming_export_saved)
            val writeFailed = stringResource(R.string.theming_export_failed)
            // the same generic picker upstream uses for opening, pointed at a create-document
            // intent: it only hands back the chosen Uri, so it serves either direction
            val saveFilePicker = filePicker { uri ->
                val wrote = runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(KbThemeFile.encode(ctx, themeName, editingNight).toByteArray())
                    } ?: error("no output stream for $uri")
                }.isSuccess
                Toast.makeText(ctx, if (wrote) saved else writeFailed, Toast.LENGTH_SHORT).show()
            }
            Button(
                onClick = {
                    // guarded like the file path: readUserColors parses stored JSON without a
                    // net, so a corrupt settings backup would otherwise crash the settings screen
                    val ok = runCatching {
                        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(themeName, KbThemeFile.encode(ctx, themeName, editingNight))
                        )
                    }.isSuccess
                    Toast.makeText(ctx, if (ok) copied else writeFailed, Toast.LENGTH_SHORT).show()
                },
                enabled = editable,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.theming_export)) }
            Button(
                onClick = {
                    saveFilePicker.launch(
                        Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json") // .kbtheme is not a registered type
                            .putExtra(Intent.EXTRA_TITLE, "$themeName.kbtheme")
                    )
                },
                enabled = editable,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.theming_export_file)) }
            Text(
                stringResource(R.string.theming_export_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )

            PreferenceCategory(stringResource(R.string.theming_category_presets))
            Button(
                onClick = { ShippedThemes.resetAll(ctx); refreshKey++ },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.theming_reset_presets)) }
            Text(
                stringResource(R.string.theming_reset_presets_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

/** The string a profile is stored as. The canonical names, not the `"soft"` alias that the
 *  presets seeded before the motion work existed still carry. */
private fun MotionProfile.stored(): String = when (this) {
    MotionProfile.EXPRESSIVE -> "expressive"
    MotionProfile.STANDARD -> "standard"
    MotionProfile.NONE -> "none"
}

@Composable
private fun motionProfileLabel(profile: MotionProfile): String = stringResource(
    when (profile) {
        MotionProfile.EXPRESSIVE -> R.string.theming_motion_expressive
        MotionProfile.STANDARD -> R.string.theming_motion_standard
        MotionProfile.NONE -> R.string.theming_motion_none
    }
)

@Composable
private fun pressedShapeLabel(shape: PressedShape): String = stringResource(
    when (shape) {
        PressedShape.UNCHANGED -> R.string.theming_pressed_shape_unchanged
        PressedShape.SQUARER -> R.string.theming_pressed_shape_squarer
        PressedShape.ROUNDER -> R.string.theming_pressed_shape_rounder
    }
)

@Composable
private fun modeLabel(mode: ThemeSlots.Mode): String = stringResource(
    when (mode) {
        ThemeSlots.Mode.FOLLOW_SYSTEM -> R.string.theming_mode_follow_system
        ThemeSlots.Mode.ALWAYS_LIGHT -> R.string.theming_mode_always_light
        ThemeSlots.Mode.ALWAYS_DARK -> R.string.theming_mode_always_dark
        ThemeSlots.Mode.SCHEDULE -> R.string.theming_mode_schedule
    }
)

/** One tappable row in the shape of [TokenSwitch]'s: a label and the value it holds. */
@Composable
private fun ScheduleRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.primary)
    }
}

/** [minutes] since midnight in the phone's own time format. */
private fun timeOfDay(ctx: Context, minutes: Int): String {
    // A fixed, transition-free date: on today's date a lenient Calendar shifts a local time that
    // does not exist, so 02:30 would render as 03:30 on the spring-forward Sunday.
    val calendar = Calendar.getInstance().apply {
        clear()
        set(2000, Calendar.JANUARY, 1, minutes / 60, minutes % 60)
    }
    return DateFormat.getTimeFormat(ctx).format(calendar.time)
}

@Composable
private fun TokenSwitch(
    label: String,
    note: String?,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        if (note != null) {
            Text(
                note,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun TokenSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    disabledNote: String? = null,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    var local by remember(value) { mutableStateOf(value) }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f))
            Text(if (enabled) format(local) else "—")
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local) },
            valueRange = range,
            enabled = enabled,
        )
        if (!enabled && disabledNote != null) {
            Text(
                disabledNote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
