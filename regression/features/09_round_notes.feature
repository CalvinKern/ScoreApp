Feature: Round notes
  The score table switches between the scores and a note for each player in each round, from the notes button or by
  tapping a player's name. Notes are typed right in the table and saved as they're typed. The keyboard's Next moves on
  to the next note, and Done on the last one closes the keyboard. Long notes wrap over up to three lines, and their
  round grows to fit. Rounds are only added from the scores, so "Add Round" is hidden while the notes show. Show Round
  Notes puts the notes button on the toolbar and a notes icon next to each name. Without it, "Show Notes" is in the ⋮
  menu, and the names switch either way.

  @smoke
  Scenario: Writing a note for a round
    Given a game "Notes" with players "Calvin, Lindsay" and settings:
      | Show Round Notes | on |
    And I tap "Add Round"
    When I tap "Show Notes"
    Then the table shows the notes
    And I don't see "Add Round"
    When I type "Phase 3 Done" into Lindsay's note for round 2
    And I tap "Show Scores"
    Then the table shows the scores
    And the system keyboard doesn't show
    When I tap the name "Lindsay"
    Then Lindsay's note for round 2 is "Phase 3 Done"
    And Lindsay's note for round 1 is empty
    And Calvin's note for round 2 is empty

  Scenario: Next moves through the notes, and Done on the last one closes the keyboard
    Given a game "Next Notes" with players "Calvin, Lindsay"
    And I tap the name "Calvin"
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
    And I tap the name "Calvin"
    And I type "Half Written" into Calvin's note for round 1
    When I tap the name "Calvin"
    Then the table shows the scores
    And the system keyboard doesn't show
    When I tap the name "Calvin"
    Then Calvin's note for round 1 is "Half Written"

  @visual
  Scenario: A long note wraps, and its round grows to fit
    Given a game "Long Notes" with players "Calvin, Lindsay, Bob, Priya"
    And I tap the name "Calvin"
    When I type "Went Out First With A Run Of Seven" into Calvin's note for round 1
    And I tap Done on the keyboard
    Then Calvin's note for round 1 shows on more than one line, and no more than three
    And the other notes for round 1 are as tall as it

  @visual
  Scenario Outline: The notes button and icon follow Show Round Notes, and the names switch either way (<setting>)
    Given a game "Notes Button <setting>" with players "Calvin" and settings:
      | Show Round Notes | <setting> |
    Then the notes icon next to "Calvin" is <icon>
    And "Show Notes" is <button>
    When I tap the name "Calvin"
    Then the table shows the notes
    And "Show Scores" is a highlighted button on the toolbar
    When I tap "Show Scores"
    Then the table shows the scores
    And "Show Notes" is <button>

    Examples:
      | setting | icon   | button                  |
      | on      | shown  | a button on the toolbar |
      | off     | hidden | in the ⋮ menu           |

  @calculator
  Scenario: Switching to the notes closes the calculator, and keeps the score
    Given a game "Calc Notes" with players "Calvin, Lindsay"
    And I tap the round 1 score for Calvin
    And I type "7" on the calculator
    When I tap the name "Calvin"
    Then the table shows the notes
    And the calculator keyboard doesn't show
    When I tap the name "Calvin"
    Then the totals are:
      | Calvin | Lindsay |
      | 7      | 0       |

  @landscape
  Scenario: The notes keep showing after rotating, and fit above the keyboard in landscape
    Given a game "Turned Notes" with players "Calvin, Lindsay"
    And I tap the name "Calvin"
    And I type "Before" into Calvin's note for round 1
    When I rotate the device to landscape
    Then the table shows the notes
    And Calvin's note for round 1 is "Before"
    When I tap Lindsay's note for round 1
    Then Lindsay's note for round 1 is above the keyboard
    When I type "After"
    And I rotate the device to portrait
    Then the table shows the notes
    And Lindsay's note for round 1 is "After"

  Scenario: Notes are kept when the game is reopened
    Given a game "Kept Notes" with players "Calvin"
    And I tap the name "Calvin"
    And I type "Remember Me" into Calvin's note for round 1
    When I close and reopen the app
    And I open the game "Kept Notes"
    Then the table shows the scores
    When I tap the name "Calvin"
    Then Calvin's note for round 1 is "Remember Me"

  Scenario: Deleting a round deletes its notes, and the later notes move up a round
    Given a game "Note Rounds" with players "Calvin"
    And I tap "Add Round"
    And I tap the name "Calvin"
    And I type "First" into Calvin's note for round 1
    And I type "Second" into Calvin's note for round 2
    And I tap the name "Calvin"
    When I choose "Delete Rounds" from the game menu
    And I check "Round 1"
    And I tap "Delete"
    And I tap the name "Calvin"
    Then the game has 1 rounds
    And Calvin's note for round 1 is "Second"

  @seed
  Scenario: Seeded notes
    Given the seed data is loaded
    When I open the game "Phase 10"
    And I tap the name "Calvin"
    Then Calvin's note for round 1 is "Phase 1 ✓, went out"
    And Calvin's note for round 2 is "Phase 2 ✓"
    And Calvin's note for round 8 is empty

  @seed
  Scenario: Seeded notes in a game played as scoring categories
    Given the seed data is loaded
    When I open the game "Wingspan"
    And I tap the name "Lindsay"
    Then Lindsay's notes for rounds 1 to 6 are "Birds", "Bonus cards", "End-of-round goals", "Eggs", "Cached food", and "Tucked cards"
