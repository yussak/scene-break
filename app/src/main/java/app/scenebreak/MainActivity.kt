package app.scenebreak

import android.app.Activity
import android.app.TimePickerDialog
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.scenebreak.application.AppUpdateSource
import app.scenebreak.application.MonitoringStatus
import app.scenebreak.application.SettingsRepository
import app.scenebreak.application.monitoringStatus
import app.scenebreak.domain.YOUTUBE
import app.scenebreak.domain.YouTubeRule
import app.scenebreak.domain.BreakDuration
import app.scenebreak.domain.FreeTime
import app.scenebreak.domain.keywordKey
import app.scenebreak.infrastructure.hasPlaybackAccess
import app.scenebreak.infrastructure.GitHubUpdates
import app.scenebreak.infrastructure.PausePreferences
import app.scenebreak.infrastructure.defaultHomePackage
import app.scenebreak.presentation.UpdateCard
import java.text.Collator
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

open class MainActivity : Activity() {
    private var youtubeAccess: Button? = null
    private lateinit var preferences: SettingsRepository
    private lateinit var targetList: LinearLayout
    private lateinit var status: TextView
    private val updateFreeTime = Runnable { showFreeTimeStatus() }
    private lateinit var usageSettings: Button
    private lateinit var overlaySettings: Button
    private lateinit var updateCard: UpdateCard

    private data class AppChoice(val packageName: String, val label: String, val displayText: String) {
        override fun toString(): String = displayText
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = PausePreferences(this)
        setContentView(R.layout.settings)
        updateCard = UpdateCard(this, createUpdateSource())

        val root = findViewById<ScrollView>(R.id.settings_root)
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
            }
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
                insets
            }
        }

        targetList = findViewById(R.id.target_list)
        findViewById<Button>(R.id.target_button).setOnClickListener { addTarget() }
        status = findViewById(R.id.monitoring_status)

        findViewById<Switch>(R.id.monitoring_switch).apply {
            isChecked = preferences.enabled
            setOnCheckedChangeListener { _, enabled ->
                preferences.enabled = enabled
                refresh()
            }
        }
        val durations = mapOf(
            R.id.break_three to BreakDuration.THREE,
            R.id.break_five to BreakDuration.FIVE,
            R.id.break_ten to BreakDuration.TEN
        )
        findViewById<RadioGroup>(R.id.break_duration).apply {
            val saved = preferences.breakDuration
            durations.forEach { (id, duration) ->
                findViewById<TextView>(id).text = getString(R.string.break_minutes, duration.minutes)
                if (duration == saved) check(id)
            }
            setOnCheckedChangeListener { _, id ->
                durations[id]?.let { preferences.breakDuration = it }
            }
        }
        findViewById<Switch>(R.id.focus_mode_switch).apply {
            isChecked = preferences.focusMode
            setOnCheckedChangeListener { _, checked ->
                preferences.focusMode = checked
                showFocusOptions()
            }
        }

        findViewById<Button>(R.id.free_time).setOnClickListener { editFreeTime() }
        usageSettings = findViewById<Button>(R.id.usage_settings_button).apply {
            setOnClickListener { openSettings(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }
        overlaySettings = findViewById<Button>(R.id.overlay_settings_button).apply {
            setOnClickListener {
                val app = Uri.fromParts("package", packageName, null)
                openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        updateCard.onResume()
        refreshYoutubeAccess()
    }

    override fun onPause() {
        status.removeCallbacks(updateFreeTime)
        updateCard.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        updateCard.close()
        super.onDestroy()
    }

    internal open fun createUpdateSource(): AppUpdateSource = GitHubUpdates(applicationContext)

    private fun editFreeTime() {
        val current = preferences.freeTime
        var start = current?.start ?: LocalTime.of(18, 0)
        var end = current?.end ?: LocalTime.of(22, 0)
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun timeButton(label: Int, initial: LocalTime, update: (LocalTime) -> Unit) {
            val button = Button(this)
            var time = initial
            button.text = getString(label, time)
            button.setOnClickListener {
                TimePickerDialog(this, { _, hour, minute ->
                    time = LocalTime.of(hour, minute)
                    update(time)
                    button.text = getString(label, time)
                }, time.hour, time.minute, true).show()
            }
            fields.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        timeButton(R.string.free_start, start) { start = it }
        timeButton(R.string.free_end, end) { end = it }
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.free_time)
            .setView(fields)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
        if (current != null) {
            builder.setNeutralButton(R.string.clear_free_time) { _, _ ->
                preferences.freeTime = null
                refresh()
            }
        }
        val dialog = builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (start == end) {
                Toast.makeText(this, R.string.free_invalid, Toast.LENGTH_SHORT).show()
            } else {
                preferences.freeTime = FreeTime(start, end)
                refresh()
                dialog.dismiss()
            }
        }
    }

    private fun showFocusOptions() {
        findViewById<Button>(R.id.focus_picker).apply {
            visibility = if (preferences.focusMode) View.VISIBLE else View.GONE
            text = if (preferences.focusSelectedOnly) {
                getString(R.string.focus_picker_count, preferences.focusApps.size, preferences.appLimits.size)
            } else {
                getString(R.string.focus_picker_all)
            }
        }
    }

    private fun chooseFocusApps(apps: List<String>, names: Map<String, String?>) {
        val content = layoutInflater.inflate(R.layout.focus_dialog, null)
        val scope = content.findViewById<RadioGroup>(R.id.focus_scope)
        val list = content.findViewById<ListView>(R.id.focus_apps)
        val empty = content.findViewById<TextView>(R.id.focus_empty)
        scope.check(if (preferences.focusSelectedOnly) R.id.focus_selected else R.id.focus_all)
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, apps.map { names[it] ?: it })
        val selected = preferences.focusApps
        apps.forEachIndexed { index, app ->
            if (app in selected) list.setItemChecked(index, true)
        }

        fun updateChoices() {
            val limited = scope.checkedRadioButtonId == R.id.focus_selected
            list.visibility = if (limited) View.VISIBLE else View.GONE
            empty.visibility = if (limited && list.checkedItemCount == 0) View.VISIBLE else View.GONE
        }
        scope.setOnCheckedChangeListener { _, _ -> updateChoices() }
        list.setOnItemClickListener { _, _, _, _ -> updateChoices() }
        updateChoices()

        AlertDialog.Builder(this)
            .setTitle(R.string.focus_picker_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                preferences.saveFocusScope(
                    scope.checkedRadioButtonId == R.id.focus_selected,
                    apps.filterIndexed { index, _ -> list.isItemChecked(index) }.toSet()
                )
                showFocusOptions()
            }
            .show()
    }

    private fun refresh() {
        findViewById<Button>(R.id.free_time).text = preferences.freeTime?.let {
            val label = if (it.start < it.end) R.string.free_range else R.string.free_overnight
            getString(label, it.start, it.end)
        } ?: getString(R.string.free_none)
        val limits = preferences.appLimits
        val appNames = limits.keys.associateWith(::appName)
        val collator = Collator.getInstance()
        val sortedApps = limits.keys.sortedWith { a, b ->
            collator.compare(appNames[a] ?: a, appNames[b] ?: b)
        }
        fun updateMonitoring() {
            refreshMonitoring(appNames.any { (app, name) -> name != null && preferences.isTargetEnabled(app) })
        }

        showFocusOptions()
        findViewById<Button>(R.id.focus_picker).setOnClickListener {
            chooseFocusApps(sortedApps, appNames)
        }
        targetList.removeAllViews()
        for (app in sortedApps) {
            val label = appNames[app] ?: app
            val seconds = limits.getValue(app)
            val duration = if (seconds < 60) {
                getString(R.string.seconds, seconds)
            } else {
                getString(R.string.minutes, seconds / 60)
            }
            val row = layoutInflater.inflate(R.layout.app_limit_row, targetList, false)
            row.findViewById<Button>(R.id.limit_button).apply {
                text = getString(R.string.app_limit_row, label, duration)
                setOnClickListener { chooseLimit(app, label) }
            }
            row.findViewById<CheckBox>(R.id.target_checkbox).apply {
                contentDescription = getString(R.string.monitor_app_description, label)
                isChecked = preferences.isTargetEnabled(app)
                setOnCheckedChangeListener { _, checked ->
                    preferences.setTargetEnabled(app, checked)
                    updateMonitoring()
                }
            }
            targetList.addView(row)
        }
        updateMonitoring()
    }

    private fun refreshMonitoring(hasTargets: Boolean) {
        val usageAllowed = hasUsageAccess()
        val overlayAllowed = Settings.canDrawOverlays(this)
        usageSettings.visibility = if (usageAllowed) View.GONE else View.VISIBLE
        overlaySettings.visibility = if (overlayAllowed) View.GONE else View.VISIBLE

        val state = monitoringStatus(preferences.enabled, hasTargets, usageAllowed, overlayAllowed)
        status.removeCallbacks(updateFreeTime)
        val monitor = Intent(this, UsageMonitorService::class.java)
        if (state == MonitoringStatus.ACTIVE) {
            try {
                startForegroundService(monitor)
            } catch (_: IllegalStateException) {
                showStatus(getString(R.string.monitoring_start_failed))
                return
            } catch (_: SecurityException) {
                showStatus(getString(R.string.monitoring_start_failed))
                return
            }
            showFreeTimeStatus()
            return
        }
        stopService(monitor)
        showStatus(when (state) {
            MonitoringStatus.NEEDS_TARGET -> getString(R.string.monitoring_needs_target)
            MonitoringStatus.NEEDS_USAGE_ACCESS -> getString(R.string.monitoring_needs_usage)
            MonitoringStatus.NEEDS_OVERLAY -> getString(R.string.monitoring_needs_overlay)
            else -> null
        })
    }

    private fun showFreeTimeStatus() {
        val window = preferences.freeTime
        if (window == null) {
            showStatus(null)
            return
        }
        val millis = System.currentTimeMillis()
        val now = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime()
        showStatus(if (now in window) getString(R.string.monitoring_free_until, window.end) else null)
        // Time pickers use whole minutes. Refresh the label without restarting the service.
        status.postDelayed(updateFreeTime, 60_000L - millis % 60_000L)
    }

    private fun showStatus(message: String?) {
        status.text = message
        status.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun appName(packageName: String): String? {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun addTarget() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val home = packageManager.defaultHomePackage()
        val configured = preferences.appLimits.keys
        val collator = Collator.getInstance()
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != packageName && it.packageName != home }
            .distinctBy { it.packageName }
            .map { it.packageName to packageManager.getApplicationLabel(it).toString() }
            .sortedWith { a, b -> collator.compare(a.second, b.second) }

        if (apps.isEmpty()) {
            Toast.makeText(this, R.string.installed_apps_empty, Toast.LENGTH_LONG).show()
            return
        }

        val labelCounts = apps.groupingBy { it.second }.eachCount()
        val choices = apps.map { (id, label) ->
            val displayText = if (labelCounts.getValue(label) > 1) "$label ($id)" else label
            AppChoice(id, label, displayText)
        }
        val content = layoutInflater.inflate(R.layout.app_picker, null)
        val list = content.findViewById<ListView>(R.id.app_picker_list)
        val adapter = object : ArrayAdapter<AppChoice>(
            this, R.layout.app_picker_row, R.id.choice_name, choices.toMutableList()
        ) {
            override fun areAllItemsEnabled() = false
            override fun isEnabled(position: Int) = requireNotNull(getItem(position)).packageName !in configured

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent)
                val available = isEnabled(position)
                row.isEnabled = available
                row.findViewById<TextView>(R.id.choice_name).apply {
                    isEnabled = available
                    setTextColor(getColor(if (available) R.color.text else R.color.added_app))
                }
                row.findViewById<TextView>(R.id.choice_status).apply {
                    isEnabled = available
                    setText(if (available) R.string.app_add_symbol else R.string.app_already_added)
                    setTextColor(getColor(if (available) R.color.accent else R.color.added_app))
                    textSize = if (available) 22f else 14f
                    importantForAccessibility = if (available) View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                }
                return row
            }
        }
        list.adapter = adapter
        list.emptyView = content.findViewById(R.id.app_search_empty)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.add_app)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        list.setOnItemClickListener { _, _, position, _ ->
            if (!adapter.isEnabled(position)) return@setOnItemClickListener
            val choice = adapter.getItem(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            chooseLimit(choice.packageName, choice.label)
        }
        content.findViewById<EditText>(R.id.app_search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(text: Editable?) {
                val query = text?.toString().orEmpty().trim()
                adapter.setNotifyOnChange(false)
                adapter.clear()
                val matches = if (query.isEmpty()) choices else choices.filter {
                    it.label.contains(query, ignoreCase = true)
                }
                adapter.addAll(matches)
                adapter.notifyDataSetChanged()
                list.setSelection(0)
            }
        })
        dialog.show()
    }

    private fun confirmRemoval(app: String, label: String, editor: AlertDialog) {
        val confirmation = AlertDialog.Builder(this)
            .setMessage(getString(R.string.remove_target_message, label))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                preferences.removeTarget(app)
                editor.dismiss()
                refresh()
            }
            .show()
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(getColor(R.color.destructive))
    }

    private fun chooseLimit(app: String, label: String) {
        val savedLimit = preferences.limitFor(app)
        val content = layoutInflater.inflate(R.layout.limit_dialog, null)
        val field = content.findViewById<EditText>(R.id.limit_minutes).apply {
            val seconds = savedLimit ?: SettingsRepository.DEFAULT_LIMIT_SECONDS
            if (seconds >= 60) {
                setText(String.format(Locale.getDefault(), "%d", seconds / 60))
            }
            requestFocus()
        }
        val editor = if (app == YOUTUBE) {
            bindYouTubeRule(content as LinearLayout)
            ScrollView(this).apply { addView(content) }
        } else content
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_limit_title, label))
            .setView(editor)
            .apply {
                if (savedLimit != null) setNeutralButton(R.string.delete, null)
            }
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnDismissListener { youtubeAccess = null }
        content.findViewById<Button>(R.id.debug_limit).setOnClickListener {
            if (app == YOUTUBE && !saveYouTubeRule(content)) return@setOnClickListener
            preferences.setLimit(app, SettingsRepository.DEBUG_LIMIT_SECONDS)
            refresh()
            dialog.dismiss()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.setOnShowListener {
            field.selectAll()
            if (savedLimit != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
                    setTextColor(getColor(R.color.destructive))
                    setOnClickListener { confirmRemoval(app, label, dialog) }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val minutes = field.text.toString().toIntOrNull()
                if (minutes == null || minutes !in SettingsRepository.MIN_MINUTES..SettingsRepository.MAX_MINUTES) {
                    field.error = getString(R.string.invalid_minutes)
                    return@setOnClickListener
                }
                if (app == YOUTUBE && !saveYouTubeRule(content)) return@setOnClickListener
                preferences.setLimit(app, minutes * 60)
                refresh()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun bindYouTubeRule(content: LinearLayout) {
        layoutInflater.inflate(R.layout.youtube_rule, content)
        val rule = preferences.youtubeRule
        val toggle = content.findViewById<Switch>(R.id.youtube_enabled)
        val options = content.findViewById<View>(R.id.youtube_options)
        content.findViewById<EditText>(R.id.youtube_words).setText(rule.words.joinToString("\n"))
        youtubeAccess = content.findViewById<Button>(R.id.youtube_access).apply {
            setOnClickListener { openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        toggle.setOnCheckedChangeListener { _, enabled ->
            options.visibility = if (enabled) View.VISIBLE else View.GONE
            if (enabled) refreshYoutubeAccess()
        }
        options.visibility = View.GONE
        toggle.isChecked = rule.enabled
    }

    private fun refreshYoutubeAccess() {
        youtubeAccess?.visibility = if (hasPlaybackAccess()) View.GONE else View.VISIBLE
    }

    private fun saveYouTubeRule(content: View): Boolean {
        val enabled = content.findViewById<Switch>(R.id.youtube_enabled).isChecked
        val field = content.findViewById<EditText>(R.id.youtube_words)
        val words = field.text.lines().map { it.trim() }.filter { keywordKey(it).isNotEmpty() }
        val unique = words.distinctBy(::keywordKey)
        if (enabled && (unique.isEmpty() || unique.size != words.size)) {
            field.requestFocus()
            field.error = getString(if (unique.isEmpty()) R.string.youtube_required else R.string.youtube_duplicate)
            return false
        }
        preferences.youtubeRule = YouTubeRule(enabled, unique)
        return true
    }
}
