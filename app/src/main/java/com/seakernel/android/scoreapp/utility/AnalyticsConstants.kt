package com.seakernel.android.scoreapp.utility

import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Created by Calvin on 2/5/21.
 * Copyright © 2021 SeaKernel. All rights reserved.
 */
object AnalyticsConstants {
    object Event {
        const val FAILED_RATING_DIALOG = "failed_rating"
        const val DEALER_REPLACED = "dealer_replaced"
        const val GAME_CREATED = "game_created"
        const val GAME_DELETED = "game_deleted"
        const val GAME_LOADED = "game_loaded"
        const val GAME_PLAYER_ADDED = "game_player_added"
        const val PLAYER_CREATE = "player_created"
        const val PLAYER_DELETED = "player_deleted"
        const val PLAYER_RENAMED = "player_renamed"
        const val SHOW_CHANGELOG = "show_changelog"
        const val SHOW_RATING_DIALOG = "show_rating"
        const val SHOW_PLAYER_STANDING_DIALOG = "show_player_standing"
        const val SHOW_ROUND_NOTES = "show_round_notes" // The score table switched to the notes
        const val SHOW_DELETE_ROUNDS = "show_delete_rounds" // The score table switched to deleting rounds
        const val ROUND_DELETED = "round_deleted"
        const val ROUND_DELETE_UNDONE = "round_delete_undone"
        const val TOGGLE_GAME_SETTING = "game_setting_changed"
        const val TOGGLE_DYNAMIC_COLOR = "dynamic_color_changed"
        const val TOGGLE_TRUE_BLACK = "true_black_changed"
        const val TOGGLE_AUTO_LOAD_GAME_SETTINGS = "auto_load_game_settings_changed"
        const val TOGGLE_CALCULATOR_DEFAULT = "calculator_default_changed"
        const val GAME_SETTINGS_AUTO_LOADED = "game_settings_auto_loaded"
        const val NEW_GAME_CLICKED = "new_game_clicked"
        // A file was picked to export to, and the export finished. Never with the file name or any data.
        const val DATA_EXPORT_STARTED = "data_export_started"
        const val DATA_EXPORT_SUCCEEDED = "data_export_succeeded"
        const val DATA_EXPORT_FAILED = "data_export_failed"
        // A backup was imported (or the last import undone). Only the mode and, on failure, why: never the file.
        const val DATA_IMPORT_STARTED = "data_import_started"
        const val DATA_IMPORT_SUCCEEDED = "data_import_succeeded"
        const val DATA_IMPORT_FAILED = "data_import_failed"
    }


    object Param {
        const val GAME_PLAYER_COUNT = FirebaseAnalytics.Param.NUMBER_OF_PASSENGERS
        const val ITEM_NAME = FirebaseAnalytics.Param.ITEM_NAME
        const val MESSAGE = FirebaseAnalytics.Param.CONTENT
        const val ENABLED = "enabled"
        const val EXPORT_TYPE = "export_type" // Which export: backup or spreadsheets (see DataExport)
        const val IMPORT_MODE = "import_mode" // replace, merge, or undo
        const val IMPORT_FAILURE = "import_failure" // not_a_backup, too_new, or error
    }

    sealed class ScreenName(val value: String) {
        data object MainActivity : ScreenName("MainActivity")
        data object GraphFragment : ScreenName("GraphFragment")
        data object GameFragment : ScreenName("GameFragment")
        data object GameListFragment : ScreenName("GameListFragment")
        data object GameSetupFragment : ScreenName("GameSetupFragment")
        data object PlayerSelectFragment : ScreenName("PlayerSelectFragment")
        data object SettingsFragment : ScreenName("SettingsFragment")
    }
}
