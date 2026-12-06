Feature: Import a backup
  Settings › Backup & Export › Import Backup reads a backup made by Export Backup (a .db file), picked with the
  system's file picker, with no storage permission. It replaces all the data or merges the backup's games into the
  ones there. The data from before the import is saved first, and Undo last import puts it back. Test files are pushed
  to Downloads from the computer; the device's data is backed up first and restored at the end.

  Background:
    Given I back up the device's data
    And a backup "replace.db" with only a game "Only Imported Game" is in Downloads
    And a backup "merge.db" that is the device's data with game 1 renamed "Merged Game" and a new date is in Downloads
    And a file "garbage.db" that isn't a database is in Downloads

  @smoke
  Scenario: Replace makes the backup's games all the games
    Given I tap the Settings icon
    When I tap "Import Backup"
    And I pick "replace.db" in Downloads
    Then I see "Import backup?"
    And the buttons are "Cancel", "Merge", and "Replace", from left to right
    When I tap "Replace"
    Then I see "Backup imported"
    And I see "Undo last import"
    And I see "Restores your data from before the import on <today's date>"
    When I go back
    Then the game list shows only "Only Imported Game"

  @smoke
  Scenario: Undo last import puts the data back as it was
    Given I imported "replace.db" with Replace
    When I tap "Undo last import"
    Then I see "Undo import?"
    When I tap "Undo"
    Then I see "Import undone"
    And I don't see "Undo last import"
    When I go back
    Then the game list is the same as before the import
    And the device's data is the same, except that a dealer_id that isn't a player (0 in old games) is now null

  @smoke
  Scenario: Merge adds the backup's games and keeps the existing ones
    Given I tap the Settings icon
    When I tap "Import Backup"
    And I pick "merge.db" in Downloads
    And I tap "Merge"
    Then I see "Backup imported"
    When I go back
    Then the game list shows "Merged Game" and every game that was there before
    And the device database's "PRAGMA foreign_key_check" shows no problems that weren't there before the import
    And the device database's "SELECT name FROM games WHERE uid = 1" is "Merged Game"
    And the game that had id 1 before has a new id, with all its rounds and scores

  Scenario: Merging the device's own backup adds nothing
    Given I export a backup to Downloads
    When I import it with Merge
    Then I see "Backup imported"
    And the game, player, round, and score counts are the same as before

  Scenario: Merging an older backup of this device doesn't duplicate the games played since
    Given I export a backup to Downloads
    And I enter "7" in the last score of the most recently played game
    When I import the backup with Merge
    Then I see "Backup imported"
    And the game, player, round, and score counts are the same as before the import
    And the game I played is still there once, with the "7" I entered

  Scenario: Merging a backup from another phone matches its players by name, but not a game of the same name
    Given a backup "other_phone.db" is in Downloads with one game, which has the id and name of the most recently
      played game here but another created date, and whose players have the names of players here but other ids
    When I import it with Merge
    Then I see "Backup imported"
    And the game list shows that game's name
    And the device database has two games with that name, one with each created date
    And there's still one player with each of the imported players' names
    And the imported game has the players that were here

  Scenario: Merging an older backup recovers deleted games and players, but not a round deleted from a game
    Given I export a backup to Downloads
    And I long press "Hearts" in the game list and tap "Delete"
    And I delete "Taylor" in Pick Players
    And the game list shows "Darts 301" with "1 Player"
    And I delete round 1 of "Wingspan"
    When I import the backup with Merge
    Then I see "Backup imported"
    And the game list shows "Hearts", with all its rounds
    And the game list shows "Darts 301" with "2 Players"
    And "Wingspan" has 5 rounds

  Scenario: A file that isn't a backup is rejected and nothing changes
    Given I tap the Settings icon
    When I tap "Import Backup"
    And I pick "garbage.db" in Downloads
    And I tap "Replace"
    Then I see "This file isn't a Score Pad backup"
    And I don't see "Undo last import"
    And the game list is unchanged

  Scenario: A backup from a newer version is rejected and nothing changes
    Given a backup "newer.db" with a user_version one past the app's is in Downloads
    And I tap the Settings icon
    When I tap "Import Backup"
    And I pick "newer.db" in Downloads
    And I tap "Merge"
    Then I see "This backup is from a newer version of Score Pad. Update the app to import it."
    And the game list is unchanged

  Scenario: An older backup is brought up to date
    Given a backup "old.db" at schema version 12 with a game "Old Game" is in Downloads
    And I tap the Settings icon
    When I tap "Import Backup"
    And I pick "old.db" in Downloads
    And I tap "Replace"
    Then I see "Backup imported"
    And the game list shows only "Old Game"

  Scenario: Rotating while choosing Replace or Merge keeps the picked file
    Given I tap the Settings icon
    When I tap "Import Backup"
    And I pick "merge.db" in Downloads
    And I rotate the device to landscape
    Then I see "Import backup?"
    When I tap "Merge"
    Then I see "Backup imported"
    And I rotate the device back to portrait

  Scenario: Canceling the picker or the dialog changes nothing
    Given I tap the Settings icon
    When I tap "Import Backup"
    And I go back
    Then the title is "Settings"
    When I tap "Import Backup"
    And I pick "replace.db" in Downloads
    And I tap "Cancel"
    Then I don't see "Undo last import"
    And the game list is unchanged
