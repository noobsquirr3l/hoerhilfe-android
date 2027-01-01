package playground.hoerhilfe

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var powerButton: Button
    private lateinit var status: TextView
    private lateinit var readings: TextView
    private lateinit var eraseNote: TextView
    private lateinit var learnButton: Button
    private lateinit var learnText: TextView
    private lateinit var talkerText: TextView
    /** Stellt alle Schalter und Regler auf die Werte in Settings. */
    private val showSettings = mutableListOf<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private val stored by lazy { getSharedPreferences("regler", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.app_name)
        loadSettings()
        setContentView(buildScreen())
    }

    override fun onResume() {
        super.onResume()
        refresh()
        refreshTalker()
    }

    override fun onPause() {
        handler.removeCallbacksAndMessages(null)
        stored.edit()
            .putBoolean("filter", Settings.filterEnabled)
            .putBoolean("mehrband", Settings.multibandEnabled)
            .putBoolean("leiseSprache", Settings.quietSpeech)
            .putBoolean("oboe", Settings.directSound)
            .putBoolean("stille", Settings.silenceReduced)
            .putBoolean("eigeneStimme", Settings.dimOwnVoice)
            .putBoolean("stimmeEntfernen", Settings.eraseOwnVoice)
            .putFloat("absenkung", Settings.dimDecibel)
            .putFloat("entfernenAbsenkung", Settings.eraseDecibel)
            .putFloat("umgebung", Settings.suppressionDecibel)
            .putFloat("stimme", Settings.gainDecibel)
            .putFloat("deutlichkeit", Settings.clarityDecibel)
            .putFloat("sLaute", Settings.softerSDecibel)
            .putFloat("waerme", Settings.warmthDecibel)
            .putInt("fassung", 30)
            .apply()
        super.onPause()
    }

    private fun loadSettings() {
        Settings.filterEnabled = stored.getBoolean("filter", Settings.filterEnabled)
        Settings.multibandEnabled = stored.getBoolean("mehrband", Settings.multibandEnabled)
        Settings.quietSpeech = stored.getBoolean("leiseSprache", Settings.quietSpeech)
        Settings.directSound = stored.getBoolean("oboe", Settings.directSound)
        Settings.silenceReduced = stored.getBoolean("stille", Settings.silenceReduced)
        Settings.dimOwnVoice = stored.getBoolean("eigeneStimme", Settings.dimOwnVoice)
        Settings.eraseOwnVoice = stored.getBoolean("stimmeEntfernen", Settings.eraseOwnVoice)
        Settings.dimDecibel = stored.getFloat("absenkung", Settings.dimDecibel)
        Settings.eraseDecibel = stored.getFloat("entfernenAbsenkung", stored.getFloat("absenkung", Settings.eraseDecibel))  // bisher ein gemeinsamer Regler
        Settings.suppressionDecibel = stored.getFloat("umgebung", Settings.suppressionDecibel)
        Settings.gainDecibel = stored.getFloat("stimme", Settings.gainDecibel)
        Settings.clarityDecibel = stored.getFloat("deutlichkeit", Settings.clarityDecibel)
        Settings.softerSDecibel = stored.getFloat("sLaute", Settings.softerSDecibel)
        Settings.warmthDecibel = stored.getFloat("waerme", Settings.warmthDecibel)
        if (stored.getInt("fassung", 0) < 27) Recommended.renewOldPresets()
        if (Settings.eraseOwnVoice) Settings.chooseErasing(true) // bis 0.30 ging beides zugleich
    }

    private fun buildScreen(): ScrollView {
        val spacing = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
        }
        powerButton = Button(this).apply {
            textSize = 28f
            setPadding(0, spacing, 0, spacing)
            setOnClickListener { if (ListeningService.engine == null) switchOn() else switchOff() }
        }
        status = TextView(this).apply {
            textSize = 18f
            minLines = 2 // Platz für Hinweise, sonst springt der Rest
            setPadding(0, spacing, 0, spacing)
        }
        column.addView(powerButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        column.addView(status)
        addFoldOut(column, spacing, R.string.help, R.string.help_close, Help.text(this))
        addLearning(column, spacing)
        addSlider(column, R.string.voice_louder, 30, { Settings.gainDecibel }) { Settings.gainDecibel = it }
        // Was sich im Betrieb ständig ändert, steht ganz unten: Dort verschiebt es keine Regler.
        eraseNote = TextView(this).apply {
            textSize = 18f
            minLines = 2
        }
        readings = TextView(this).apply {
            textSize = 18f
            minLines = 6
        }
        val measurements = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, spacing, 0, 0)
            addView(eraseNote)
            addView(readings)
        }
        addMoreSettings(column, spacing, measurements)
        column.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, spacing))
        addFoldOut(column, spacing, R.string.about, R.string.about_close, getString(R.string.about_text), projectPageButton())
        column.addView(measurements)
        column.addView(TextView(this).apply {
            textSize = 18f
            // Nicht aus BuildConfig: Die Versuchs-App bekommt ihre Nummer erst beim Packen.
            text = getString(R.string.version, packageManager.getPackageInfo(packageName, 0).versionName)
            setPadding(0, spacing, 0, 0)
        })
        return ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        }
    }

    /** Alles, was man im Alltag nicht braucht, klappt erst auf Knopfdruck auf, auch die Messwerte ganz unten. */
    private fun addMoreSettings(outer: LinearLayout, spacing: Int, measurements: View) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, spacing, 0, 0)
        }
        val button = Button(this).apply { textSize = 22f }
        fun show(visible: Boolean) {
            column.visibility = if (visible) View.VISIBLE else View.GONE
            measurements.visibility = column.visibility
            button.text = getString(if (visible) R.string.fewer_settings else R.string.more_settings)
        }
        show(false)
        button.setOnClickListener { show(column.visibility != View.VISIBLE) }
        outer.addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        outer.addView(column, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        addSwitch(column, R.string.erase_own_voice, { Settings.eraseOwnVoice }) {
            Settings.chooseErasing(it)
            showSettings.forEach { show -> show() }
        }
        addSlider(column, R.string.remove_even_more, 30, { Settings.eraseDecibel }) { Settings.eraseDecibel = it }
        addSwitch(column, R.string.own_voice_quieter, { Settings.dimOwnVoice }) {
            Settings.chooseDimming(it)
            showSettings.forEach { show -> show() }
        }
        addSlider(column, R.string.how_much_quieter, 30, { Settings.dimDecibel }) { Settings.dimDecibel = it }
        addSwitch(column, R.string.noise_filter, { Settings.filterEnabled }) { Settings.filterEnabled = it }
        addSwitch(column, R.string.quiet_speech, { Settings.quietSpeech }) { Settings.quietSpeech = it }
        addSwitch(column, R.string.silence_quieter, { Settings.silenceReduced }) { Settings.silenceReduced = it }
        addSwitch(column, R.string.raise_quiet_sounds, { Settings.multibandEnabled }) { Settings.multibandEnabled = it }
        addSlider(column, R.string.dampen_surroundings, SUPPRESSION_STEPS, { Settings.suppressionDecibel }) {
            Settings.suppressionDecibel = it
        }
        addSlider(column, R.string.voice_clearer, 20, { Settings.clarityDecibel }) { Settings.clarityDecibel = it }
        addSlider(column, R.string.softer_s, 12, { Settings.softerSDecibel }) { Settings.softerSDecibel = it }
        addSlider(column, R.string.sound_warmer, 12, { Settings.warmthDecibel }) { Settings.warmthDecibel = it }
        addSwitch(column, R.string.direct_sound, { Settings.directSound }) { Settings.directSound = it }
        column.addView(Button(this).apply {
            textSize = 22f
            text = getString(R.string.recommended_settings)
            setOnClickListener {
                Recommended.apply()
                showSettings.forEach { it() }
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Ein längerer Text klappt unter dem Knopf auf; unten steht der Knopf zum Schließen noch einmal. */
    private fun addFoldOut(column: LinearLayout, spacing: Int, open: Int, close: Int, content: CharSequence, extra: View? = null) {
        val openButton = Button(this).apply { textSize = 22f }
        val closeButton = Button(this).apply {
            textSize = 22f
            text = getString(close)
        }
        val longText = TextView(this).apply {
            textSize = 20f
            text = content
            setPadding(0, spacing / 2, 0, spacing)
        }
        fun show(visible: Boolean) {
            openButton.text = getString(if (visible) close else open)
            longText.visibility = if (visible) View.VISIBLE else View.GONE
            closeButton.visibility = longText.visibility
            extra?.visibility = longText.visibility
        }
        show(false)
        openButton.setOnClickListener { show(longText.visibility != View.VISIBLE) }
        closeButton.setOnClickListener { show(false) }
        column.addView(openButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        column.addView(longText)
        extra?.let { column.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        column.addView(closeButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        column.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, spacing))
    }

    /** Öffnet erst beim Antippen den Browser. Die App selbst lädt nichts und braucht dafür kein Internet-Recht. */
    private fun projectPageButton() = Button(this).apply {
        textSize = 20f
        isAllCaps = false
        text = getString(R.string.project_page)
        setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_PAGE)))
            } catch (_: ActivityNotFoundException) {
                isEnabled = false // kein Browser auf dem Handy
            }
        }
    }

    private fun addLearning(column: LinearLayout, spacing: Int) {
        talkerText = TextView(this).apply {
            textSize = 26f
            setPadding(0, 0, 0, spacing / 2)
        }
        learnButton = Button(this).apply {
            textSize = 22f
            setOnClickListener { toggleLearning() }
        }
        learnText = TextView(this).apply {
            textSize = 20f
            setPadding(0, spacing / 2, 0, spacing / 2)
        }
        column.addView(talkerText)
        column.addView(learnButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        column.addView(learnText)
    }

    private fun toggleLearning() {
        if (ListeningService.engine?.ownVoice?.learningPercent != null) {
            Settings.learningCancelled = true
            return
        }
        Settings.learningCancelled = false
        Settings.learningResult = null
        Settings.learningRequested = true
        if (ListeningService.engine == null) switchOn()
    }

    private fun refreshOwnVoice(ownVoice: OwnVoice?) {
        val percent = ownVoice?.learningPercent
        learnButton.text = when {
            percent != null -> getString(R.string.cancel)
            ownVoice?.profileKnown == true || VoiceProfileStore(this).load() != null -> getString(R.string.learn_again)
            else -> getString(R.string.learn)
        }
        learnText.text = when {
            ownVoice?.failure != null -> getString(R.string.recognition_failed, ownVoice.failure)
            percent != null -> getString(R.string.learning_prompt, percent, getString(R.string.reading_text))
            else -> Settings.learningResult ?: ""
        }
    }

    /** Öfter als alles andere, damit die Anzeige mitkommt, wenn sich zwei abwechseln. */
    private fun refreshTalker() {
        val shown = when (ListeningService.engine?.ownVoice?.talker) {
            null -> ""
            Talker.NOBODY -> getString(R.string.talker_nobody)
            Talker.UNSURE -> getString(R.string.talker_unsure)
            Talker.SELF -> getString(R.string.talker_self)
            Talker.OTHER -> getString(R.string.talker_other)
        }
        if (talkerText.text.toString() != shown) talkerText.text = shown
        handler.postDelayed(::refreshTalker, 50)
    }

    private fun addSwitch(column: LinearLayout, name: Int, value: () -> Boolean, onChange: (Boolean) -> Unit) {
        val spacing = (10 * resources.displayMetrics.density).toInt()
        column.addView(Switch(this).apply {
            text = getString(name)
            textSize = 22f
            isChecked = value()
            setPadding(0, spacing, 0, spacing)
            setOnCheckedChangeListener { _, checked ->
                onChange(checked)
            }
            showSettings += { isChecked = value() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun addSlider(
        column: LinearLayout, name: Int, maximum: Int, value: () -> Float, onChange: (Float) -> Unit,
    ) {
        val spacing = (16 * resources.displayMetrics.density).toInt()
        val label = TextView(this).apply { textSize = 22f }
        fun showValue(decibel: Int) {
            label.text = getString(R.string.slider_value, getString(name), decibel)
        }
        showValue(value().roundToInt())
        val slider = SeekBar(this).apply {
            max = maximum
            progress = value().roundToInt()
            contentDescription = getString(name)
            setPadding(spacing, spacing, spacing, spacing * 2)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, position: Int, fromUser: Boolean) {
                    showValue(position)
                    onChange(position.toFloat())
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            showSettings += { progress = value().roundToInt() }
        }
        column.addView(label)
        column.addView(slider, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun switchOn() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(wanted.toTypedArray(), 1)
            return
        }
        // Nur für Tests im Emulator, der keine Kopfhörer hat: am start … --ez ohne_kopfhoerer true
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val withoutHeadphones =
            debuggable && intent.getBooleanExtra(ListeningService.EXTRA_WITHOUT_HEADPHONES, false)
        startForegroundService(
            Intent(this, ListeningService::class.java)
                .putExtra(ListeningService.EXTRA_WITHOUT_HEADPHONES, withoutHeadphones)
        )
    }

    private fun switchOff() {
        ListeningService.message = null
        stopService(Intent(this, ListeningService::class.java))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            switchOn()
        } else {
            Settings.learningRequested = false
            ListeningService.message = getString(R.string.permission_needed)
        }
    }

    private fun refresh() {
        val engine = ListeningService.engine
        powerButton.text = getString(if (engine == null) R.string.power_on else R.string.power_off)
        status.text = when {
            engine == null -> ListeningService.message ?: getString(R.string.status_plug_in)
            engine.measurement == null -> getString(R.string.status_starting)
            Settings.eraseOwnVoice && engine.tooSlow -> getString(R.string.status_net_too_slow)
            else -> getString(R.string.status_running)
        }
        readings.text = engine?.measurement?.let { describe(it, engine.ownVoice) + if (BuildConfig.SHOW_TIMER) "\n" + engine.effortNote else "" } ?: getString(R.string.readings_later)
        refreshOwnVoice(engine?.ownVoice)
        showEraseNote(engine?.ownVoice)
        handler.postDelayed(::refresh, 150)
    }

    /** Läuft das Netz, und wenn nicht, warum? */
    private fun showEraseNote(ownVoice: OwnVoice?) {
        val note = if (ownVoice?.learningPercent != null) null else when (ownVoice?.eraseState) {
            null, EraseState.OFF -> null
            EraseState.RUNNING -> getString(R.string.erase_running, ownVoice.shownRemovedDecibel) +
                if (BuildConfig.SHOW_TIMER) "  ⏱ " + DateUtils.formatElapsedTime(ownVoice.eraserSeconds.toLong()) else ""
            EraseState.STARTING -> getString(R.string.erase_starting)
            EraseState.NOT_LEARNED -> getString(R.string.erase_not_learned)
            EraseState.HARDLY_CAUGHT -> getString(R.string.erase_hardly, ownVoice.checkedDecibel)
            EraseState.BROKEN -> getString(R.string.erase_broken)
        }
        eraseNote.text = note ?: ""
    }

    private fun describe(measurement: Measurement, ownVoice: OwnVoice?): String {
        val delay = measurement.delayMilliseconds?.let { getString(R.string.delay_about, it) }
            ?: getString(R.string.delay_unknown)
        val readings = getString(
            R.string.readings, delay, measurement.averageComputeMilliseconds, measurement.slowestComputeMilliseconds,
            measurement.dropouts, measurement.skipped, measurement.path,
        )
        ownVoice?.eraseMilliseconds?.let { return readings + "\n" + getString(R.string.erase_reading, it, ownVoice.shownRemovedDecibel) }
        if (ownVoice?.talker == null) return readings
        return readings + "\n" + getString(R.string.recognition_reading, ownVoice.computeMilliseconds, ownVoice.similarity)
    }

    private companion object {
        const val SUPPRESSION_STEPS = 60
        const val PROJECT_PAGE = "https://github.com/noobsquirr3l/tabletop-hearing-android"
    }
}
