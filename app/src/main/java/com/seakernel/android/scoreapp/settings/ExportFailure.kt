package com.seakernel.android.scoreapp.settings

/**
 * An export's failure as crash reports get it: the exception types and stack traces, without their messages. A file
 * provider's errors can have the file's name in them, which the user typed, and crash reports never include what the
 * user entered.
 */
class ExportFailure private constructor(message: String, cause: Throwable?) : Exception(message, cause) {

    companion object {
        /** Deep enough for any real cause chain, and it stops a chain that loops */
        private const val MAX_CAUSES = 8

        fun of(export: DataExport, error: Throwable): ExportFailure =
            withoutMessage(error, "Couldn't export the ${export.analyticsName}: ${error.javaClass.name}", 0)

        /** For an import, or undoing one ([action] is its analytics name) */
        fun ofImport(action: String, error: Throwable): ExportFailure =
            withoutMessage(error, "Couldn't $action the backup: ${error.javaClass.name}", 0)

        private fun withoutMessage(error: Throwable, message: String, depth: Int): ExportFailure {
            val cause = error.cause?.takeIf { it !== error && depth < MAX_CAUSES }
            return ExportFailure(message, cause?.let { withoutMessage(it, it.javaClass.name, depth + 1) })
                .apply { stackTrace = error.stackTrace }
        }
    }
}
