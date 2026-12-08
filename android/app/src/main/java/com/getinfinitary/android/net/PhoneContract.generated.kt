// Written by scripts/generate-phone-contract.ts from docs/contract.json and the computer's own owners of each name; never edit it by hand.
package com.getinfinitary.android.net

/** The connection contract's names and numbers, as the iPhone's `PhoneContract` reads them. */
object PhoneContract {
    const val CARD_CURRENT_UPDATE_SEEN = "card-current-update-seen"
    const val CARD_CURRENT_UPDATE_SEEN_SINCE = 13
    const val SCENE_OBSERVATIONS = "native-scene-observations"
    const val SCENE_OBSERVATIONS_SINCE = 12
    const val PHONE_DIAGNOSTICS_SINCE = 14
    const val FOLDED_INTO_16_SINCE = 16
    const val VERSION = "16.0.0"
    const val VIEW_FLOOR = 15
    const val PAIR_PATH = "/pair"
    const val CONNECTION_PATH = "/connection"
    const val MAX_FRAME_BYTES = 67108864
    const val FRAME_PARTS = "frame-parts"
    const val CARD_ANNOTATIONS = "card-annotations"
    const val BOARD_WITHOUT_CLOSED = "board-without-closed"
    const val SECRETS_ASK = "secrets-ask"
    const val SECRETS_BRING = "secrets-bring"
    const val SECRET_BRING_CARD_PREFIX = "card-secrets-bring-"
    const val CARD_ANSWER_SKIPPED = "card-answer-skipped"
    const val CARD_ANSWERED_BY_CREWMATE = "card-answered-by-crewmate"
    const val SETTINGS_CURRENT = "settings-current"
    const val CARD_DRAFTS = "card-drafts"
    const val CHOICE_ATTACHMENTS = "choice-attachments"
    const val CATCH_UP_SHOWN = "catch-up-shown"
    const val REMOVAL_NOTICE = "removal-notice"
    const val DRAFT_QUIET_MS = 400
    const val PHONE_PUSH = "phone-push"
    const val PHONE_PUSH_WITHDRAW = "phone-push-withdraw"
    const val PUSH_RELAY = "https://push.getinfinitary.com/v1/push"
    const val PRIVACY_POLICY_PAGE = "https://getinfinitary.com/privacy/"
    const val DOWNLOADS_PAGE = "https://getinfinitary.com/downloads/"
    const val APP_STORE_PAGE = "https://apps.apple.com/app/infinitary/id6838484382"
    const val MESSAGES_WHILE_READING = "messages-while-reading"
    const val HOME_UPDATE = "home-update"
    const val HOME_UPDATE_FOLDED = 17
    const val TAKE_BACK_MESSAGE = "take-back-message"
    const val OWN_THEMES_WORKED = "own-themes-worked"
    const val CREW_GROUPING = "crew-grouping"
    const val AUTOMATION_SEVERAL_TIMES = "automation-several-times"
    const val AUTOMATION_PREVIEW_RULE = "automation-preview-rule"
    const val PROJECT_FILE_RULES = "project-file-rules"
    const val SENT_PICTURES = "sent-pictures"
    const val SENT_FILES = "sent-files"
    const val PICTURE_SETS = "message-picture-sets"
    const val CREWMATE_TAB_FILES = "crewmate-tab-files"
    const val PAST_CARD_FILES = "past-card-files"
    const val PLAN_STEPS_IN_BODY = "plan-steps-in-body"
    const val TAKE_BACK_WINDOW_MS: Double = 60000.0
    const val CARDS = "inf:cards:list"
    const val FEED = "inf:feed:recent"
    val HERE_WORDS: List<String> = listOf("This computer", "this computer")
    const val PLACE_THIS = "placeThisComputer"
    const val PLACE_HERE = "placeHere"
    const val WELCOME_BODY_MARK = "data-inf-app-body=\"welcome\""
    const val WELCOME_TITLE = "How we work"
    const val CARD_WORDS_MARK = "data-inf-card-words"
    const val SAID_LIST = "[list]"
    const val PLACE_ON = "placeOn"
}

/** What the phone asks the computer, and whether each ask changes something there, from the contract's own effect. */
enum class PhoneRequest(val channel: String, val changes: Boolean) {
    Converse("inf:converse", true),
    LastTurn("inf:conversation:last-turn", false),
    Board("inf:tasks:board", false),
    Conversation("inf:conversation:thread", false),
    Detail("inf:tasks:detail", false),
    Search("inf:tasks:search", false),
    Crew("inf:tasks:crewmate", false),
    Live("inf:tasks:crewmate:live", false),
    Result("inf:tasks:crewmate:result", false),
    Run("inf:task:run", true),
    Pin("inf:task:pin", true),
    Steer("inf:task:steer", true),
    Interrupt("inf:task:interrupt", true),
    Notifications("inf:settings:notifications:get", false),
    ConversationState("inf:conversation:state", false),
    Computers("inf:computers:presence", false),
    SecretApprovals("inf:secrets:approvals", false),
    SecretEnroll("inf:secrets:enroll", true),
    SecretDecide("inf:secrets:decide", true),
    SecretKeep("inf:secrets:keep", true),
    SecretBring("inf:secrets:bring", true),
    Integrations("inf:integrations:list", false),
    SignIn("inf:integrations:sign-in", true),
    SignInReturn("inf:integrations:sign-in-return", true),
    SignInCancel("inf:integrations:sign-in-cancel", true),
    IntegrationRemove("inf:integrations:remove", true),
    KeepClient("inf:integrations:client", true),
    IntegrationCheck("inf:integrations:check", true),
    Accounts("inf:accounts:list", false),
    Quota("inf:quota:snapshot", false),
    Providers("inf:auth:providers", false),
    DevicesShown("inf:devices:shown", false),
    DeviceSignIns("inf:devices:sign-ins", false),
    FirstmateAccount("inf:settings:firstmate-account:get", false),
    Automations("inf:automation:list", false),
    AutomationHistory("inf:automation:history", false),
    AutomationPreview("inf:automation:preview", false),
    AutomationProjects("inf:projects:list", false),
    AutomationApply("inf:automation:apply", true),
    AutomationState("inf:automation:state", true),
    AutomationPauseAll("inf:automation:pause-all", true),
    AutomationSave("inf:automation:save", true),
    UsageSummary("inf:usage:summary", false),
    Projects("inf:repos:list", false),
    ProjectsFolder("inf:repos:folder", false),
    ProjectConfigure("inf:repos:configure", true),
    Runbooks("inf:settings:runbooks:get", false),
    RunbookSet("inf:settings:runbooks:set", true),
    HomeUpdate("inf:home-update:status", false),
    HomeUpdateInstall("inf:home-update:install", true),
    HomeUpdateLater("inf:home-update:later", true),
    DevicesPush("inf:devices:push", true),
    TakeBack("inf:conversation:take-back", true),
    CrewGrouping("inf:settings:crew-grouping:get", false),
    CrewGroupingSet("inf:settings:crew-grouping:set", true),
    OwnThemes("inf:settings:own-themes:get", false),
    SentPicture("inf:pictures:sent", false),
    FirstRun("inf:app:first-run", false),
}

/** What the phone asks about a card, and whether each ask changes something there. */
enum class PhoneCardRequest(val channel: String, val changes: Boolean) {
    Act("inf:cards:act", true),
    Close("inf:cards:close", true),
    Seen("inf:cards:seen", true),
    SeenUpdate("inf:cards:seen-update", true),
    Thread("inf:cards:thread", false),
    Past("inf:cards:past", false),
    Reply("inf:cards:reply", true),
    Picture("inf:cards:picture", false),
    Typeface("inf:cards:typeface", false),
    Media("inf:cards:media", false),
    Data("inf:cards:data", false),
    Log("inf:cards:log", false),
    Minimize("inf:cards:minimize", true),
    NoteDone("inf:cards:note-done", true),
    Drafts("inf:cards:drafts", false),
    Draft("inf:cards:draft", true),
    File("inf:cards:file", false),
}

/** What one request may carry (the iPhone's `PhoneLimits`). */
object PhoneLimits {
    const val IMAGES = 4
    const val MESSAGE_PICTURES = 26214400
    const val IMAGE_BASE_64 = 7500000
    const val TEXT = 20000
    const val STEER = 4000
    const val REPLY = 4000
}

/** The asks a crewmate card's page may make for its live reads: only reads, never a panel's store, files or work. */
val CARD_READ_CHANNELS: Set<String> = setOf(
    "inf:automation:kept",
    "inf:automation:list",
    "inf:batches:list",
    "inf:cards:list",
    "inf:computers:resources",
    "inf:feed:recent",
    "inf:forges:changes",
    "inf:knowledge:collections",
    "inf:knowledge:concepts",
    "inf:knowledge:direction",
    "inf:knowledge:directions",
    "inf:knowledge:entry",
    "inf:knowledge:findings",
    "inf:knowledge:graph",
    "inf:quota:snapshot",
    "inf:settings:current",
    "inf:sql:query",
    "inf:tasks:board",
    "inf:tasks:detail",
    "inf:tasks:search",
)
