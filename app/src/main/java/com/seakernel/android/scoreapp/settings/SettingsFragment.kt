package com.seakernel.android.scoreapp.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.CompoundButton
import android.widget.Switch
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.ViewGroupCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import com.seakernel.android.scoreapp.BuildConfig
import com.seakernel.android.scoreapp.R
import com.seakernel.android.scoreapp.database.DatabaseImporter
import com.seakernel.android.scoreapp.databinding.FragmentSettingsBinding
import com.seakernel.android.scoreapp.utility.AnalyticsConstants
import com.seakernel.android.scoreapp.utility.AppPreferences
import com.seakernel.android.scoreapp.utility.UsageData
import com.seakernel.android.scoreapp.utility.applyWindowInsetsCutout
import com.seakernel.android.scoreapp.utility.applyWindowInsetsNavigationPadding
import com.seakernel.android.scoreapp.utility.logEvent
import com.seakernel.android.scoreapp.utility.logScreenView
import com.seakernel.android.scoreapp.utility.openChangelog
import com.seakernel.android.scoreapp.utility.rateApp
import com.seakernel.android.scoreapp.utility.setVisible
import org.threeten.bp.LocalDateTime

/**
 * App-wide settings and information about the app
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    private val exportViewModel: DataExportViewModel by viewModels()

    // The system's save dialog, one per file type. Registered with the screen, so a file picked while the screen was
    // being recreated (like rotating) still exports.
    private val chooseBackupFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument(DataExport.BACKUP.mimeType)
    ) { uri -> exportTo(DataExport.BACKUP, uri) }
    private val chooseSpreadsheetsFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument(DataExport.SPREADSHEETS.mimeType)
    ) { uri -> exportTo(DataExport.SPREADSHEETS, uri) }

    private val importViewModel: DataImportViewModel by viewModels()

    // The system's file picker. Backups are SQLite files, but providers label .db files differently (or not at all),
    // so any file can be picked, and the importer checks it.
    private val chooseImportFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        importViewModel.pendingFile = uri
        ImportBackupDialog().show(childFragmentManager, ImportBackupDialog.TAG)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.toolbar.setNavigationOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }

        ViewGroupCompat.installCompatInsetsDispatch(binding.root)
        binding.appBar.applyWindowInsetsCutout()
        binding.settingsContainer.applyWindowInsetsNavigationPadding()

        initGames()
        initAppearance()
        initPrivacy()
        initBackup()
        initAbout()
    }

    private fun initPrivacy() {
        binding.shareUsageDataSwitch.isChecked = AppPreferences.isShareUsageDataEnabled(requireContext())
        binding.shareUsageDataRow.actAsSwitch(binding.shareUsageDataSwitch, ::setShareUsageDataEnabled)

        binding.shareCrashReportsSwitch.isChecked = AppPreferences.isShareCrashReportsEnabled(requireContext())
        binding.shareCrashReportsRow.actAsSwitch(binding.shareCrashReportsSwitch, ::setShareCrashReportsEnabled)
    }

    private fun setShareUsageDataEnabled(enabled: Boolean) {
        UsageData.setUsageStatisticsEnabled(requireContext(), enabled)
    }

    private fun setShareCrashReportsEnabled(enabled: Boolean) {
        UsageData.setCrashReportsEnabled(requireContext(), enabled)
    }

    override fun onResume() {
        super.onResume()
        logScreenView(AnalyticsConstants.ScreenName.SettingsFragment)
    }

    private fun initAppearance() {
        // Dynamic color is only supported on Android 12+, older devices always use the app colors
        binding.dynamicColorRow.setVisible(DynamicColors.isDynamicColorAvailable())

        binding.dynamicColorSwitch.isChecked = AppPreferences.isDynamicColorEnabled(requireContext())
        binding.dynamicColorRow.actAsSwitch(binding.dynamicColorSwitch, ::setDynamicColorEnabled)

        binding.trueBlackSwitch.isChecked = AppPreferences.isTrueBlackEnabled(requireContext())
        binding.trueBlackRow.actAsSwitch(binding.trueBlackSwitch, ::setTrueBlackEnabled)
    }

    private fun initGames() {
        binding.autoLoadSettingsSwitch.isChecked = AppPreferences.isAutoLoadGameSettingsEnabled(requireContext())
        binding.autoLoadSettingsRow.actAsSwitch(binding.autoLoadSettingsSwitch, ::setAutoLoadSettingsEnabled)

        binding.calculatorDefaultSwitch.isChecked = AppPreferences.isCalculatorDefaultEnabled(requireContext())
        binding.calculatorDefaultRow.actAsSwitch(binding.calculatorDefaultSwitch, ::setCalculatorDefaultEnabled)
    }

    private fun initBackup() {
        binding.exportBackupRow.setOnClickWhileShown { chooseExportFile(DataExport.BACKUP) }
        binding.exportSpreadsheetsRow.setOnClickWhileShown { chooseExportFile(DataExport.SPREADSHEETS) }

        // One export at a time, they're quick
        exportViewModel.isExporting().observe(viewLifecycleOwner) { exporting ->
            for (row in listOf(binding.exportBackupRow, binding.exportSpreadsheetsRow)) {
                row.isEnabled = !exporting
                row.alpha = if (exporting) DISABLED_ALPHA else 1f
            }
        }
        exportViewModel.getResult().observe(viewLifecycleOwner) { result -> result?.let(::showExportResult) }

        initImport()
    }

    private fun initImport() {
        binding.importBackupRow.setOnClickWhileShown {
            try {
                chooseImportFile.launch(arrayOf("*/*"))
            } catch (e: ActivityNotFoundException) {
                Snackbar.make(binding.root, R.string.importFailed, Snackbar.LENGTH_LONG).show()
            }
        }
        binding.undoImportRow.setOnClickWhileShown {
            val time = importViewModel.getLastImportTime().value ?: return@setOnClickWhileShown
            UndoImportDialog.newInstance(formatImportTime(time)).show(childFragmentManager, UndoImportDialog.TAG)
        }

        childFragmentManager.setFragmentResultListener(ImportBackupDialog.REQUEST, viewLifecycleOwner) { _, bundle ->
            val uri = importViewModel.pendingFile ?: return@setFragmentResultListener
            importViewModel.pendingFile = null
            val merge = bundle.getBoolean(ImportBackupDialog.KEY_MERGE)
            importViewModel.import(uri, if (merge) DatabaseImporter.Mode.MERGE else DatabaseImporter.Mode.REPLACE)
        }
        childFragmentManager.setFragmentResultListener(UndoImportDialog.REQUEST, viewLifecycleOwner) { _, _ ->
            importViewModel.undoLastImport()
        }

        importViewModel.getLastImportTime().observe(viewLifecycleOwner) { time ->
            binding.undoImportRow.setVisible(time != null)
            if (time != null) {
                binding.undoImportSummary.text = getString(R.string.settingsUndoImportSummary, formatImportTime(time))
            }
        }
        // One import or undo at a time. Exports stay available: each reads in a transaction, so it gets the data from
        // before or after the import, never part of it.
        importViewModel.isWorking().observe(viewLifecycleOwner) { working ->
            for (row in listOf(binding.importBackupRow, binding.undoImportRow)) {
                row.isEnabled = !working
                row.alpha = if (working) DISABLED_ALPHA else 1f
            }
        }
        importViewModel.getResult().observe(viewLifecycleOwner) { result -> result?.let(::showImportResult) }
    }

    private fun formatImportTime(millis: Long): String =
        DateUtils.formatDateTime(
            requireContext(),
            millis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR,
        )

    private fun showImportResult(result: DataImportViewModel.Result) {
        val message = when (result.outcome) {
            DataImportViewModel.Outcome.SUCCEEDED ->
                if (result.action == DataImportViewModel.Action.UNDO) R.string.importUndone else R.string.importSucceeded
            DataImportViewModel.Outcome.NOT_A_BACKUP -> R.string.importNotABackup
            DataImportViewModel.Outcome.TOO_NEW -> R.string.importTooNew
            DataImportViewModel.Outcome.FAILED -> R.string.importFailed
        }
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
        importViewModel.resultShown()
    }

    private fun chooseExportFile(export: DataExport) {
        val launcher = when (export) {
            DataExport.BACKUP -> chooseBackupFile
            DataExport.SPREADSHEETS -> chooseSpreadsheetsFile
        }
        try {
            launcher.launch(export.fileName(LocalDateTime.now()))
        } catch (e: ActivityNotFoundException) {
            // Some devices (like TVs) have no save dialog
            Snackbar.make(binding.root, R.string.exportFailed, Snackbar.LENGTH_LONG).show()
        }
    }

    /** Called with no file when the save dialog was canceled, which does nothing */
    private fun exportTo(export: DataExport, uri: Uri?) {
        if (uri == null) return
        exportViewModel.export(export, uri)
    }

    private fun showExportResult(result: DataExportViewModel.Result) {
        val message = if (result.succeeded) {
            when (result.export) {
                DataExport.BACKUP -> R.string.exportBackupSaved
                DataExport.SPREADSHEETS -> R.string.exportSpreadsheetSaved
            }
        } else {
            R.string.exportFailed
        }
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
        exportViewModel.resultShown()
    }

    private fun initAbout() {
        binding.changelogRow.setOnClickListener { openChangelog() }
        binding.rateRow.setOnClickListener { rateApp() }
        binding.versionText.text =
            getString(R.string.settingsVersionFormat, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    }

    private fun setDynamicColorEnabled(enabled: Boolean) {
        logEvent(AnalyticsConstants.Event.TOGGLE_DYNAMIC_COLOR) {
            putBoolean(AnalyticsConstants.Param.ENABLED, enabled)
        }
        AppPreferences.setDynamicColorEnabled(requireContext(), enabled)
        // Dynamic colors are applied when an activity is created, so recreate to pick up the change
        requireActivity().recreate()
    }

    private fun setTrueBlackEnabled(enabled: Boolean) {
        logEvent(AnalyticsConstants.Event.TOGGLE_TRUE_BLACK) {
            putBoolean(AnalyticsConstants.Param.ENABLED, enabled)
        }
        AppPreferences.setTrueBlackEnabled(requireContext(), enabled)
        // The true black overlay is applied when the activity is created, so recreate to pick up the change
        requireActivity().recreate()
    }

    private fun setAutoLoadSettingsEnabled(enabled: Boolean) {
        logEvent(AnalyticsConstants.Event.TOGGLE_AUTO_LOAD_GAME_SETTINGS) {
            putBoolean(AnalyticsConstants.Param.ENABLED, enabled)
        }
        AppPreferences.setAutoLoadGameSettingsEnabled(requireContext(), enabled)
    }

    private fun setCalculatorDefaultEnabled(enabled: Boolean) {
        logEvent(AnalyticsConstants.Event.TOGGLE_CALCULATOR_DEFAULT) {
            putBoolean(AnalyticsConstants.Param.ENABLED, enabled)
        }
        AppPreferences.setCalculatorDefaultEnabled(requireContext(), enabled)
    }

    /** A tap queued before the screen went away is dropped once it's gone, like the switches' (see [actAsSwitch]) */
    private fun View.setOnClickWhileShown(onClick: () -> Unit) {
        setOnClickListener { if (_binding != null) onClick() }
    }

    /**
     * Tapping the row toggles its switch, and screen readers hear the row as that switch: its text, then whether it's
     * on. Otherwise, they'd stop on the row without hearing the switch's state, and then on the switch on its own.
     *
     * [onToggled] saves the switch's new state, but only while this screen's view is up: a tap queued before the screen
     * went away can still toggle a switch once it's gone, and the screen has no context to save it with then.
     */
    private fun View.actAsSwitch(switch: CompoundButton, onToggled: (Boolean) -> Unit) {
        switch.setOnCheckedChangeListener { _, isChecked -> if (_binding != null) onToggled(isChecked) }
        setOnClickListener { switch.toggle() }
        switch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.checked = if (switch.isChecked) {
                    AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                } else {
                    AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                }
            }

            // Sent after a tap toggles the switch, so it's announced as on or off
            override fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) {
                super.onInitializeAccessibilityEvent(host, event)
                event.isChecked = switch.isChecked
            }
        })
    }

    companion object {
        // Material's opacity for disabled content
        private const val DISABLED_ALPHA = 0.38f

        fun newInstance() = SettingsFragment()
    }
}
