package com.seakernel.android.scoreapp.settings

import android.app.Dialog
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.seakernel.android.scoreapp.R

/**
 * Asks whether a picked backup replaces the data or merges into it. Sends [REQUEST] back with [KEY_MERGE]; Cancel
 * sends nothing.
 */
class ImportBackupDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.importDialogTitle)
            .setMessage(R.string.importDialogMessage)
            // Cancel goes on the left as the neutral button, so Merge and Replace sit together on the right
            .setPositiveButton(R.string.importReplace) { _, _ -> send(merge = false) }
            .setNegativeButton(R.string.importMerge) { _, _ -> send(merge = true) }
            .setNeutralButton(android.R.string.cancel, null)
            .create()

    private fun send(merge: Boolean) {
        parentFragmentManager.setFragmentResult(REQUEST, bundleOf(KEY_MERGE to merge))
    }

    companion object {
        const val TAG = "ImportBackupDialog"
        const val REQUEST = "importBackup"
        const val KEY_MERGE = "merge"
    }
}

/** Asks before undoing the last import, which was backed up on [ARG_DATE]. Sends [REQUEST] back when confirmed. */
class UndoImportDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.undoImportDialogTitle)
            .setMessage(getString(R.string.undoImportDialogMessage, requireArguments().getString(ARG_DATE)))
            .setPositiveButton(R.string.undoImportConfirm) { _, _ ->
                parentFragmentManager.setFragmentResult(REQUEST, Bundle())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()

    companion object {
        const val TAG = "UndoImportDialog"
        const val REQUEST = "undoImport"
        private const val ARG_DATE = "date"

        fun newInstance(date: String) = UndoImportDialog().apply { arguments = bundleOf(ARG_DATE to date) }
    }
}
