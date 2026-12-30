Feature: Backup and export
  Settings › Backup & Export saves the app's data to a file the user picks, with the system's save dialog: a backup
  (a copy of the database, which a later import will read) or a zip of CSV files to look at in a spreadsheet. No
  storage permission is asked for. The files are checked on the computer after pulling them from the device.

  @smoke
  Scenario: Export Backup saves a copy of the database with the latest game in it
    Given a game "Backup Check" with players "Calvin, Lindsay"
    And I enter "12" for Calvin in round 1
    And I go back
    And I tap the Settings icon
    When I tap "Export Backup"
    Then the save dialog suggests "score_pad-<date>-<time>-v15.db"
    When I save the file to Downloads
    Then I see "Backup saved"
    And the title is "Settings"
    When I pull the newest export from Downloads
    Then the backup's "PRAGMA integrity_check" is "ok"
    And the backup's "PRAGMA user_version" is "15"
    And the backup's "SELECT COUNT(*) FROM room_master_table" is "1"
    And the backup's "SELECT name FROM games ORDER BY uid DESC LIMIT 1" is "Backup Check"
    And the backup's "SELECT s.score FROM scores s JOIN rounds r ON r.uid = s.round_id JOIN games g ON g.uid = r.game_id JOIN players p ON p.uid = s.player_id WHERE g.name = 'Backup Check' AND p.name = 'Calvin'" is "12.0"

  @smoke
  Scenario: Export for Spreadsheets saves a zip of CSV files with the latest game in it
    Given a game "CSV Check" with players "Calvin, Lindsay"
    And I enter "8" for Lindsay in round 1
    And I go back
    And I tap the Settings icon
    When I tap "Export for Spreadsheets (CSV)"
    Then the save dialog suggests "score_pad-<date>-<time>-v15-csv.zip"
    When I save the file to Downloads
    Then I see "Spreadsheet export saved"
    When I pull the newest export from Downloads
    Then the zip has "README.txt", "scores_with_names.csv", "game_player_entity.csv", "games.csv", "players.csv", "rounds.csv", and "scores.csv", and nothing else
    And every CSV file in the zip opens as a spreadsheet
    And "scores_with_names.csv" has a row with game_name "CSV Check", round "1", player_name "Lindsay", seat "2", and score "8.0"
    And the last row of "games.csv" has name "CSV Check", and a lastPlayed in UTC (ending in "Z") no earlier than its
      date
    And "scores_with_names.csv" has CSV Check's date and lastPlayed from "games.csv" as game_created and
      game_last_played, in the phone's time zone and to the second, like "2026-12-06 17:02:03"
    And "README.txt" says "Database schema version: 15"
    And "README.txt" names the phone's time zone, like "exported in (America/Denver)"

  Scenario: Backup & Export says what each option does
    Given I am on the game list
    When I tap the Settings icon
    Then I see "Backup & Export"
    And I see "Save a copy of all your games"
    And I see "Android's device backup, if it's on, also saves your games automatically."
    And I see "To view in a spreadsheet app. Can't be imported back into Score Pad."

  Scenario: Commas in names stay in one spreadsheet cell
    Given a game "Hearts, Friday" with players "Calvin, Lindsay"
    And I enter "3" for Calvin in round 1
    And I go back
    And I tap the Settings icon
    When I tap "Export for Spreadsheets (CSV)"
    And I save the file to Downloads
    And I pull the newest export from Downloads
    Then every CSV file in the zip opens as a spreadsheet
    And the last row of "games.csv" has name "Hearts, Friday"
    And "scores_with_names.csv" has a row with game_name "Hearts, Friday", player_name "Calvin", and score "3.0"

  @seed
  Scenario: The spreadsheet export has every row of the backup
    Given the seed data is loaded
    And I tap the Settings icon
    When I tap "Export Backup"
    And I save the file to Downloads
    And I tap "Export for Spreadsheets (CSV)"
    And I save the file to Downloads
    And I pull the two newest exports from Downloads
    Then each table's file in the zip has a header row and then as many rows as that table has in the backup
    And "scores_with_names.csv" has as many rows (after its header) as the backup's scores table

  Scenario: Canceling the save dialog exports nothing
    Given I am on the game list
    And I tap the Settings icon
    And I note the files in Downloads
    When I tap "Export Backup"
    And I go back
    Then the title is "Settings"
    And I don't see "Backup saved"
    And Downloads has no new files

  Scenario: Two exports in a row don't overwrite each other
    Given I am on the game list
    And I tap the Settings icon
    When I tap "Export Backup"
    And I save the file to Downloads
    And I wait 2 seconds
    And I tap "Export Backup"
    And I save the file to Downloads
    Then Downloads has two new "score_pad-<date>-<time>-v15.db" files with different times

  @landscape
  Scenario: Rotating while the save dialog is open still exports
    Given I am on the game list
    And I tap the Settings icon
    When I tap "Export Backup"
    And I rotate the device to landscape
    And I save the file to Downloads
    Then the title is "Settings"
    And I see "Backup saved"
    When I pull the newest export from Downloads
    Then the backup's "PRAGMA integrity_check" is "ok"
    When I rotate the device to portrait
    Then the title is "Settings"
