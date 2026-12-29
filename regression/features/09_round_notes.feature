Feature: Round notes
  The score table switches between the scores and a note for each player in each round, from "Show Notes" ("Show Scores"
  while the notes show). Show Round Notes puts that button on the toolbar; without it, it's in the ⋮ menu. It stays
  there, highlighted, while the notes show. Notes are typed right in the table and saved as they're typed, and an empty
  note shows its round, like "Note #2". The keyboard's Next moves on to the next note, and Done on the last one closes
  the keyboard. Notes capitalize the start of a sentence. Long notes wrap over up to three lines, and the round's notes
  all grow to fit. Rounds are only added from the scores, so "Add Round" is hidden while the notes show.

  @smoke
  Scenario: Writing a note for a round
    Given a game "Notes" with players "Calvin, Lindsay" and settings:
      | Show Round Notes | on |
    And I tap "Add Round"
    When I choose "Show Notes" from the game menu
    Then the table shows the notes
    And I don't see "Add Round"
    And Calvin's note for round 2 is empty, showing "Note #2"
    When I type "Phase 3 done" into Lindsay's note for round 2
    And I choose "Show Scores" from the game menu
    Then the table shows the scores
    And the system keyboard doesn't show
    When I choose "Show Notes" from the game menu
    Then Lindsay's note for round 2 is "Phase 3 done"
    And Lindsay's note for round 1 is empty
    And Calvin's note for round 2 is empty

  Scenario: Next moves through the notes, and Done on the last one closes the keyboard
    Given a game "Next Notes" with players "Calvin, Lindsay"
    And I choose "Show Notes" from the game menu
    When I tap Calvin's note for round 1
    And I type "First"
    And I tap Next on the keyboard
    Then Lindsay's note for round 1 has the cursor
    When I type "Second"
    And I tap Done on the keyboard
    Then the system keyboard doesn't show
    And Calvin's note for round 1 is "First"
    And Lindsay's note for round 1 is "Second"

  Scenario: A note being typed is kept when switching back to the scores
    Given a game "Half Notes" with players "Calvin"
    And I choose "Show Notes" from the game menu
    And I type "Half written" into Calvin's note for round 1
    When I choose "Show Scores" from the game menu
    Then the table shows the scores
    And the system keyboard doesn't show
    When I choose "Show Notes" from the game menu
    Then Calvin's note for round 1 is "Half written"

  @visual
  Scenario: A long note wraps, and its round grows to fit
    Given a game "Long Notes" with players "Calvin, Lindsay, Bob, Priya"
    And I choose "Show Notes" from the game menu
    When I type "Went out first with a run of seven" into Calvin's note for round 1
    And I hide the keyboard
    Then Calvin's note for round 1 shows on more than one line, and no more than three
    And the other notes for round 1 are as tall as it

  @visual
  Scenario Outline: The notes button follows Show Round Notes, and the names don't switch the table (<setting>)
    Given a game "Notes Button <setting>" with players "Calvin" and settings:
      | Show Round Notes | <setting> |
    Then "Show Notes" is <button>
    And there's no notes icon next to "Calvin"
    When I tap the name "Calvin"
    Then the table shows the scores
    When I choose "Show Notes" from the game menu
    Then the table shows the notes
    And "Show Scores" is <scores button>
    When I choose "Show Scores" from the game menu
    Then the table shows the scores
    And "Show Notes" is <button>

    Examples:
      | setting | button                  | scores button                       |
      | on      | a button on the toolbar | a highlighted button on the toolbar |
      | off     | in the ⋮ menu           | highlighted in the ⋮ menu           |

  @calculator
  Scenario: Switching to the notes closes the calculator, and keeps the score
    Given a game "Calc Notes" with players "Calvin, Lindsay"
    And I tap the round 1 score for Calvin
    And I type "7" on the calculator
    When I choose "Show Notes" from the game menu
    Then the table shows the notes
    And the calculator keyboard doesn't show
    When I choose "Show Scores" from the game menu
    Then the totals are:
      | Calvin | Lindsay |
      | 7      | 0       |

  @landscape
  Scenario: The notes keep showing after rotating, and their keyboard leaves them in sight in landscape
    Given a game "Turned Notes" with players "Calvin, Lindsay"
    And I choose "Show Notes" from the game menu
    And I type "Before" into Calvin's note for round 1
    When I rotate the device to landscape
    Then the table shows the notes
    And Calvin's note for round 1 is "Before"
    When I tap Lindsay's note for round 1
    # A tablet's keyboard leaves room above it, and a phone's opens its full-screen editor instead
    Then Lindsay's note for round 1 shows above the keyboard, or in the keyboard's full-screen editor on a phone
    When I type "After"
    And I rotate the device to portrait
    Then the table shows the notes
    And Lindsay's note for round 1 is "After"

  Scenario: Notes are kept when the game is reopened
    Given a game "Kept Notes" with players "Calvin"
    And I choose "Show Notes" from the game menu
    And I type "Remember me" into Calvin's note for round 1
    When I close and reopen the app
    And I open the game "Kept Notes"
    Then the table shows the scores
    When I choose "Show Notes" from the game menu
    Then Calvin's note for round 1 is "Remember me"

  Scenario: Deleting a round deletes its notes, and the later notes move up a round
    Given a game "Note Rounds" with players "Calvin"
    And I tap "Add Round"
    And I choose "Show Notes" from the game menu
    And I type "First" into Calvin's note for round 1
    And I type "Second" into Calvin's note for round 2
    And I choose "Show Scores" from the game menu
    When I choose "Delete Rounds" from the game menu
    And I delete round 1
    And I tap "Done"
    And I choose "Show Notes" from the game menu
    Then the game has 1 rounds
    And Calvin's note for round 1 is "Second"

  Scenario: Undo puts a deleted round's notes back, and the notes show again once done
    Given a game "Note Undo" with players "Calvin"
    And I tap "Add Round"
    And I choose "Show Notes" from the game menu
    And I type "First" into Calvin's note for round 1
    And I type "Second" into Calvin's note for round 2
    When I choose "Delete Rounds" from the game menu
    Then the table shows the scores
    When I delete round 1
    And I tap "Undo"
    And I tap "Done"
    Then the table shows the notes
    And Calvin's note for round 1 is "First"
    And Calvin's note for round 2 is "Second"

  @seed
  Scenario: Seeded notes
    Given the seed data is loaded
    When I open the game "Phase 10"
    And I choose "Show Notes" from the game menu
    Then Calvin's note for round 1 is "Phase 1 ✓, went out"
    And Calvin's note for round 2 is "Phase 2 ✓"
    And Calvin's note for round 8 is empty

  @seed
  Scenario: Seeded notes in a game played as scoring categories
    Given the seed data is loaded
    When I open the game "Wingspan"
    And I choose "Show Notes" from the game menu
    Then Lindsay's notes for rounds 1 to 6 are "Birds", "Bonus cards", "End-of-round goals", "Eggs", "Cached food", and "Tucked cards"
