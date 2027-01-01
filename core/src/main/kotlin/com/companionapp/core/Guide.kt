package com.companionapp.core

/** A screen the guide can link to. The app maps each one to a route in one place. */
enum class GuideDestination(val label: String) {
    CHAT("Chat"), THEIR_PAGE("their page"), SETTINGS("Settings"), CHAT_SETTINGS("Chat settings"),
    MESSAGES_SETTINGS("Messages they start"), PHONE("Phone setup"), LOOKING_SETTINGS("Looking things up"),
    PICTURE_SETTINGS("Picture settings"), MODELS("Models and spending"), KEYS("Keys"),
    RECENT_CALLS("Recent calls"), REPLY_MODEL("Reply model"), DATA("Your data"), SHARE("Companion 2"),
    DEVELOPER("Developer"), WHO_ARE("Who they are"), PROFILE("Shareable summary"),
    PROFILE_SEARCH("Search details"), HOW_THEY_TEXT("How they text"),
    FEELINGS("Feelings"), CLOSENESS("Closeness"), PICTURES("Pictures"), DESCRIBE_CHANGE("Describe a change"),
    TRY_MESSAGE("Try a message"), HISTORY("History"), MEMORY("What they remember"),
    MEMORY_FORGOTTEN("Forgotten on purpose"), MEMORY_HOW("How they remember"), TODAY("Today"),
    ROUTINE_HOURS("Routine and hours"), PEOPLE("People"), PLACES("Places and trips"),
    STORYLINES("Storylines"), THEIR_PAST("Their past"), DIARY("Diary"), SEASONS("Seasons and holidays"),
    FOLLOW_UPS("Things to follow up"), BIG_CHANGES("Big changes"), TOGETHER("Yours together");

    companion object {
        private val renamed = mapOf(
            "routines" to ROUTINE_HOURS,
            "reply_pace" to HOW_THEY_TEXT,
            "edit_details" to WHO_ARE,
            "profile_search" to PROFILE_SEARCH,
            "search" to PROFILE_SEARCH,
        )

        /** Null for anything unrecognised, so an unknown link opens nothing. */
        fun fromId(id: String): GuideDestination? {
            val key = id.trim()
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
                ?: renamed[key.lowercase()]
        }
    }
}

data class GuideTopic(
    val id: String,
    val question: String,
    val steps: List<String>,
    val destinations: List<GuideDestination> = emptyList(),
    val wordings: List<String> = emptyList(),
)

/** Where Help was opened from: decides which topics are offered before anything is typed. */
enum class GuideContext(val topicIds: List<String>) {
    CHAT(listOf("send", "message-actions", "retry", "their-page", "reply-later-busy", "reply-later-pace")),
    SETTINGS(listOf("keys", "cap", "texts-first", "backup", "privacy", "updates")),
    EDITOR(listOf("edit-basics", "hours", "activity", "profile", "describe-change", "undo")),
    FIRST_RUN(listOf("create", "import-card", "restore", "keys", "privacy")),
    KEYS(listOf("keys")),
}

/** The bundled "How do I…?" guide: searched on the phone, no network and no AI. */
object Guide {
    private const val PAGE = "In Chat, tap their name at the top to open their page."
    private const val SETTINGS = "In Chat, tap the “Settings” button at the top."
    private const val EDIT = "Tap “Edit details”."

    private fun t(id: String, question: String, steps: List<String>, vararg destinations: GuideDestination,
                  also: List<String> = emptyList()) = GuideTopic(id, question, steps, destinations.toList(), also)

    val topics: List<GuideTopic> = listOf(
        // Chat
        t("send", "How do I send a message?", listOf(
            "In Chat, type in the “Message” box and tap “Send”.",
            "Without a key, a line offers “Connect”. What you typed stays on the phone until then."),
            GuideDestination.CHAT, also = listOf("talk to them", "start chatting", "my message was not sent")),
        t("message-actions", "How do I edit, delete or react to a message?", listOf(
            "In Chat, press and hold the message.",
            "Tap an emoji, or “Reply”, “Copy”, “Edit” or “Delete”. Not every message offers all of them.",
            "After “Delete”, tap “Undo” within a few seconds to keep it."),
            GuideDestination.CHAT, also = listOf("react with emoji", "quote a message", "copy a message", "undo delete")),
        t("retry", "How do I get a different reply?", listOf(
            "Press and hold their reply and tap “Retry”.",
            "Read what will be replaced, say what should be different if you like, then tap “Retry”."),
            GuideDestination.CHAT, also = listOf("regenerate answer", "redo their reply", "I don't like what they said")),
        t("why", "Why did they say that?", listOf(
            "Press and hold their message and tap “Why they said this”."),
            GuideDestination.CHAT, also = listOf("explain their reply", "what made them say this")),
        t("photo", "How do I send a photo?", listOf(
            "In Chat, tap “Photo” beside the message box and choose a picture.",
            "When it says “Photo ready to send”, tap “Send”."),
            GuideDestination.CHAT, also = listOf("attach an image", "share a picture with them")),
        t("reply-now", "How do I get their reply sooner?", listOf(
            "While a reply is waiting, tap “Get reply now” in Chat, or “Wake them” if they're asleep."),
            GuideDestination.CHAT, also = listOf("wake them up", "they are taking too long", "no reply yet")),
        t("chat-behaviour", "How do I turn off Seen or the typing delay?", listOf(
            SETTINGS, "Tap “Chat”.",
            "Switch “Show \"Seen\" under your messages” or “Pace replies like a person”."),
            GuideDestination.CHAT_SETTINGS, also = listOf("read receipts", "reply at once", "typing speed", "typos")),

        // Their page and life
        t("their-page", "Where is their page?", listOf(
            PAGE, "Rows there open their life, what's between you two and who they are."),
            GuideDestination.THEIR_PAGE, also = listOf("see their profile and life", "open companion page")),
        t("today", "What are they doing today?", listOf(PAGE, "Tap “Today”."),
            GuideDestination.TODAY, also = listOf("where are they right now", "their day schedule")),
        t("diary", "Where is their diary?", listOf(PAGE, "Tap “Diary”, then an entry.",
            "To fix one, tap “Correct it”."), GuideDestination.DIARY, also = listOf("journal entries")),
        t("people", "How do I add or change the people in their life?", listOf(
            PAGE, "Tap “People”.", "Tap “Add someone”, or tap a person to change them."),
            GuideDestination.PEOPLE, also = listOf("add a friend", "add a sister", "family members list")),
        t("trip", "How do I add a trip or a stay somewhere else?", listOf(
            PAGE, "Tap “Places and trips”.", "Tap “Add a trip” and fill in “Place”, “From” and “Until (that day too)”."),
            GuideDestination.PLACES, also = listOf("they are travelling", "holiday away", "move for a while")),
        t("storylines", "What is going on in their life lately?", listOf(
            PAGE, "Tap “Storylines”.", "Tap “Start a storyline” to add one, or “End it” to close one."),
            GuideDestination.STORYLINES, also = listOf("add a storyline", "end a storyline")),
        t("past", "How do I add something from their past?", listOf(
            PAGE, "Tap “Their past”.", "Tap “Add an event”, or “Draft from a sentence”."),
            GuideDestination.THEIR_PAST, also = listOf("childhood event", "backstory that shaped them")),
        t("seasons", "How do I change their weather or holidays?", listOf(
            PAGE, "Tap “Seasons and holidays”."),
            GuideDestination.SEASONS, also = listOf("festivals", "climate")),
        t("big-changes", "How do I control big changes in their life?", listOf(
            PAGE, "Tap “Big changes”.",
            "Answer “Yes” or “No” to anything waiting, or use the switches under “How their life can change”."),
            GuideDestination.BIG_CHANGES, also = listOf("stop them changing", "breakup", "moving city", "approve a change")),
        t("closeness", "How close are we, and can I change it?", listOf(
            PAGE, "Tap “Closeness”.",
            "See “How fast you can get close” and “Start over from a stage”."),
            GuideDestination.CLOSENESS, also = listOf("relationship level", "reset closeness", "go slower")),
        t("together", "Where are the things we share?", listOf(PAGE, "Tap “Yours together”."),
            GuideDestination.TOGETHER, also = listOf("inside jokes", "shared history")),

        // Editing who they are
        t("edit-basics", "How do I change their name or other details?", listOf(
            PAGE, EDIT, "Change what you want and tap “Save”.",
            "If “Check what this changes” opens, look it over and tap “Apply”."),
            GuideDestination.WHO_ARE, also = listOf("edit personality", "change age", "what they call you",
                "change the relationship", "change how they look", "change interests")),
        t("profile", "How do I change their shareable summary?", listOf(
            PAGE, "Tap “Shareable summary”.", "Edit the text and tap “Save”, or use “Redraft” for a new draft."),
            GuideDestination.PROFILE, also = listOf("rewrite bio", "share their summary")),
        t("search", "How do I find something you wrote about them?", listOf(
            EDIT, "Tap “Search details”.", "Search by words, or pick a tag or a person."),
            GuideDestination.PROFILE_SEARCH, also = listOf("search details", "search profile", "find a detail",
                "look up something you wrote")),
        t("describe-change", "How do I describe a change in one sentence?", listOf(
            PAGE, "Tap “Describe a change”, write it and tap “Propose”.",
            "Check the draft, then tap “Apply”."),
            GuideDestination.DESCRIBE_CHANGE, also = listOf("they got a new job", "something happened to them")),
        t("undo", "How do I undo a change to them?", listOf(
            PAGE, "Tap “History”.", "Tap “Undo” on the change."),
            GuideDestination.HISTORY, also = listOf("see earlier changes", "revert an edit")),
        t("feelings", "How do I change their mood or feelings?", listOf(
            PAGE, "Tap “Feelings”.",
            "Use “Set a feeling for now”, or the switches for emotions, mood and needs."),
            GuideDestination.FEELINGS, also = listOf("they seem hurt", "stop them getting upset", "clear a feeling")),
        t("try", "How do I see how they would answer without sending?", listOf(
            PAGE, "Tap “Try a message”, type “Your message” and tap “Try it”.",
            "This asks the model, so it counts towards today's spending."),
            GuideDestination.TRY_MESSAGE, also = listOf("test a message", "preview a reply", "compare models")),

        // Routines
        t("hours", "How do I change their hours?", listOf(
            PAGE, "Tap “Routine and hours”.",
            "Under “Sleep” or an activity, tap “Edit” on a block, or “Add hours”.",
            "Tap “Save changes”, then “Save”."),
            GuideDestination.ROUTINE_HOURS, also = listOf("change work hours", "when they sleep", "edit routine",
                "wake up time", "change their schedule")),
        t("activity", "How do I add work, study or another regular activity?", listOf(
            PAGE, EDIT, "Under “What fills their week?”, pick a kind, or tap “Add an activity” or “Add another activity”.",
            "Tap “Save”. Set its times later in “Routine and hours”."),
            GuideDestination.WHO_ARE, also = listOf("new job", "add a hobby to their week", "their week")),
        t("reply-later-busy", "How do I make them reply later when they're busy?", listOf(
            "This is about when they're free. To change how fast they usually answer instead, see “Reply pace”.",
            PAGE, "Tap “Routine and hours” and set the hours and “Phone” state for that time.",
            "Tap “Save changes”, then “Save”."),
            GuideDestination.ROUTINE_HOURS, also = listOf("make them reply later", "reply later",
                "busy at work", "phone off at work")),
        t("reply-later-pace", "How do I change their reply pace?", listOf(
            "This is about how long they usually take. For times they're busy, see “Routine and hours”.",
            PAGE, "Tap “How they text”.",
            "Under “Their pace”, pick Quick, Steady, Slow or Patchy for “How quickly they usually reply”, then tap “Save”."),
            GuideDestination.HOW_THEY_TEXT, also = listOf("make them reply later", "reply later",
                "reply faster or slower", "take longer to answer")),

        // Texting style and messages they start
        t("style", "How do I change the way they text?", listOf(
            PAGE, "Tap “How they text”.",
            "Change “Casing”, the usual words per message, “Emoji they use” or “Samples”, then tap “Save”."),
            GuideDestination.HOW_THEY_TEXT, also = listOf("shorter messages", "fewer emoji", "lowercase",
                "texting style")),
        t("never-words", "How do I stop them using a word?", listOf(
            PAGE, "Tap “How they text”.",
            "Add it under “Words they never use”, one per line, then tap “Save”."),
            GuideDestination.HOW_THEY_TEXT, also = listOf("never say this", "ban a phrase", "things they don't do")),
        t("texts-first", "How do I stop or limit them texting first?", listOf(
            SETTINGS, "Tap “Messages they start”.",
            "Switch “Let them text you first now and then”, or set “At most this many a day”."),
            GuideDestination.MESSAGES_SETTINGS, also = listOf("they message too much", "let them text me first")),
        t("quiet-hours", "How do I set quiet hours?", listOf(
            SETTINGS, "Tap “Messages they start”.", "Set “Quiet hours from” and “Quiet hours until”."),
            GuideDestination.MESSAGES_SETTINGS, also = listOf("no messages at night", "do not disturb")),
        t("phone-setup", "Why do their messages arrive late?", listOf(
            SETTINGS, "Tap “Messages they start”, then “Phone setup”.",
            "Do each step on that screen, then tap “Done”."),
            GuideDestination.PHONE, also = listOf("notifications not working", "battery", "no notification")),

        // Memory and follow-ups
        t("memories", "How do I see what they remember about me?", listOf(
            PAGE, "Tap “What they remember”.", "Use “Search” or the filters to find something."),
            GuideDestination.MEMORY, also = listOf("memory list", "what do they know about me")),
        t("remember-this", "How do I tell them to remember something?", listOf(
            PAGE, "Tap “What they remember”.",
            "Tap the plus button, “Tell them something to remember”, write it and tap “Save”."),
            GuideDestination.MEMORY, also = listOf("add a memory", "keep this in mind", "pin a fact")),
        t("fix-memory", "How do I correct or forget a memory?", listOf(
            PAGE, "Tap “What they remember”, then the memory.",
            "To correct it, change the text and tap “Save”.",
            "To forget it, open the menu at the top and tap “Forget”. The original message stays in Chat."),
            GuideDestination.MEMORY, also = listOf("delete a memory", "they remember it wrong", "make them forget")),
        t("forgotten", "Can they learn something again after I made them forget it?", listOf(
            PAGE, "Tap “What they remember”, open the menu and tap “Forgotten on purpose”.",
            "Tap “Let them learn this again”."),
            GuideDestination.MEMORY_FORGOTTEN, also = listOf("undo forget", "allow memory again")),
        t("forgetting", "Do they forget things by themselves?", listOf(
            PAGE, "Tap “What they remember”, open the menu and tap “How they remember”.",
            "Set “How often they ask again” and the forgetting switches.",
            "“Never forget this” on a single memory keeps it."),
            GuideDestination.MEMORY_HOW, also = listOf("stop forgetting", "how memory works")),
        t("follow-ups", "Where are the things they'll follow up on?", listOf(
            PAGE, "Tap “Things to follow up”.",
            "Tap “Add one”, or use “Done”, “Called off” or “Mute” on an item."),
            GuideDestination.FOLLOW_UPS, also = listOf("reminders", "stop asking about it", "plans", "check in later")),

        // Pictures
        t("pictures-on", "How do I turn pictures on or off?", listOf(
            SETTINGS, "Tap “Pictures”.", "Switch “Requested pictures” or “Spontaneous pictures”.",
            "Pictures cost money and count towards today's cap."),
            GuideDestination.PICTURE_SETTINGS, also = listOf("picture price", "selfies", "stop pictures")),
        t("make-pictures", "How do I give them a picture?", listOf(
            PAGE, "Tap “Pictures”.",
            "Tap “Make their pictures”, or “Add” to use one from your phone."),
            GuideDestination.PICTURES, also = listOf("set their photo", "profile picture", "avatar")),
        t("main-picture", "How do I change their main picture?", listOf(
            PAGE, "Tap “Pictures”, then the picture you want.", "Tap “Make main”.",
            "“Change the main picture” can also rotate it Daily or Weekly."),
            GuideDestination.PICTURES, also = listOf("switch avatar", "remove a picture")),

        // Web lookups
        t("web", "How do I let them look things up?", listOf(
            SETTINGS, "Tap “Looking things up”.",
            "Add a “DeepSeek key” and tap “Save key”.", "Switch on “Let them look things up”."),
            GuideDestination.LOOKING_SETTINGS, also = listOf("web search", "internet", "news about their interests")),
        t("web-limits", "How do I limit what they search for?", listOf(
            SETTINGS, "Tap “Looking things up”.",
            "Use “Never search for (one word or name per line)”, “Allow their city in searches” and “Searches and page reads a day”.",
            "“What they found” lists what was kept; tap “Forget” to remove one."),
            GuideDestination.LOOKING_SETTINGS, also = listOf("what they found", "block a search topic")),

        // Keys and spending
        t("keys", "How do I add or replace a key?", listOf(
            "Keys are under “Settings”, then “Models and spending”, then “Keys & providers”.",
            "Tap “choose a service” for “Chat” (replies, memory, their life and pictures) or “In-app help” (profile suggestions), pick OpenRouter, DeepSeek or Refuseless, paste its key and save.",
            "Each role can have its own key, or share one that is already saved.",
            "For looking things up, add a DeepSeek key and choose it for searches.",
            "To remove a key, find it under “Saved keys” and tap “Remove”. Keys stay on this phone and aren't in backups."),
            GuideDestination.KEYS, also = listOf("api key", "openrouter", "deepseek", "connect", "remove key")),
        t("cap", "How do I change the daily spending cap?", listOf(
            SETTINGS, "Tap “Models and spending”.", "Change “Daily cap in dollars”.",
            "At the cap, replies pause until midnight."),
            GuideDestination.MODELS, also = listOf("spend limit", "too expensive", "replies stopped")),
        t("costs", "What has it cost me?", listOf(
            SETTINGS, "Tap “Models and spending” to see today's and this week's spending.",
            "Tap “Recent calls” for each call."),
            GuideDestination.MODELS, GuideDestination.RECENT_CALLS, also = listOf("usage", "bill", "money spent")),
        t("model", "How do I change the model that answers?", listOf(
            SETTINGS, "Tap “Models and spending”, then “Reply model”.",
            "Pick one, tap “Run the test”, then “Switch to” that model or keep the current one."),
            GuideDestination.REPLY_MODEL, also = listOf("different AI", "switch model")),

        // Data and backup
        t("backup", "How do I back up my chat and companion?", listOf(
            SETTINGS, "Tap “Your data”, then “Back up now”, and choose where to save it.",
            "Keys aren't in the file."),
            GuideDestination.DATA, also = listOf("save a copy of everything", "move to a new phone")),
        t("restore", "How do I restore a backup?", listOf(
            "On a new start, tap “Restore backup (.zip)”.",
            "Otherwise open “Settings”, “Your data”, then “Restore from a backup”.",
            "Look over what will be replaced before you confirm."),
            GuideDestination.DATA, also = listOf("get my chat back", "load backup")),
        t("export", "How do I save the character or the chat as a file?", listOf(
            SETTINGS, "Tap “Your data”.", "Tap “Save as a character card” or “Save the chat as text”."),
            GuideDestination.DATA, also = listOf("export chat", "export character card")),
        t("import-card", "How do I import a character card?", listOf(
            "On a new start, tap “Import character card (.json)”.",
            "Otherwise open “Settings”, “Your data”, then “Load a character card”.",
            "A card doesn't restore chats."),
            GuideDestination.DATA, also = listOf("load a character", "use a json file")),
        t("delete", "How do I delete my data?", listOf(
            SETTINGS, "Tap “Your data”.",
            "Under “Delete”, choose what to delete, or “Delete everything”. It is permanent, so back up first."),
            GuideDestination.DATA, also = listOf("wipe the chat", "start over", "reset their life", "erase")),
        t("companion-2", "How do I share with Companion 2?", listOf(
            SETTINGS, "Tap “Your data”, then “Companion 2”.", "Switch on “Allow”, then tap “Sync”."),
            GuideDestination.SHARE, also = listOf("sync to the other app", "stop sharing")),

        // Privacy and updates
        t("privacy", "What leaves my phone?", listOf(
            "Your chat and companion are stored on this phone.",
            "To reply, the parts needed are sent through OpenRouter, asking for providers that don't keep a copy.",
            "If you turn on “Looking things up”, searches go to DeepSeek. They come from their interests and life, not your chats.",
            "“Companion 2” gets data only if you switch on “Allow”."),
            GuideDestination.LOOKING_SETTINGS, GuideDestination.SHARE, also = listOf("privacy", "is my chat private", "who can see my messages")),
        t("background", "How do I let things happen while the app is closed?", listOf(
            SETTINGS, "In Settings, switch “Background work” on or off."),
            GuideDestination.SETTINGS, also = listOf("turn on background work", "background work",
                "nothing happens overnight")),
        t("updates", "How do behaviour updates work?", listOf(
            SETTINGS, "Tap “Developer” and find “Behaviour”.",
            "Choose “GitHub repo” or “Update server” under “Where updates come from”, then tap “Check now”.",
            "“Roll back” goes back to the earlier one."),
            GuideDestination.DEVELOPER, also = listOf("update the app's behaviour", "check for updates", "version")),
        t("create", "How do I create someone?", listOf(
            "On the first screen, tap “Create someone” and give a name.",
            "Tap “Start chatting”, or “Add details” first. Details can wait."),
            also = listOf("new companion", "get started", "set up")),
    )

    /** Opens the screen [link] means, or null. An unknown link opens nothing. */
    fun resolve(link: String): GuideDestination? = GuideDestination.fromId(link)

    fun forContext(context: GuideContext): List<GuideTopic> =
        context.topicIds.mapNotNull { id -> topics.firstOrNull { it.id == id } }

    private val filler = ("a an the to of in on at is are am be i my me we you your they them their theirs she her he " +
        "his him it its do does did can could would will how where with for and or").split(' ').toSet()

    private fun words(text: String): List<String> = text.lowercase().replace("'", "").replace("’", "")
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() && it !in filler }
        .map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }

    /** Best matches first; empty when the guide doesn't cover the question. */
    fun search(query: String): List<GuideTopic> {
        val q = words(query)
        if (q.isEmpty()) return emptyList()
        val set = q.toSet()
        return topics.map { topic ->
            val phrases = (listOf(topic.question) + topic.wordings).map(::words)
            val known = phrases.flatten().toSet()
            val covered = set.count { it in known }.toDouble() / set.size
            val closest = phrases.maxOf { p ->
                if (p == q) 10.0 else set.intersect(p.toSet()).size.toDouble() / set.union(p.toSet()).size
            }
            topic to if (covered >= 0.6) closest + covered else 0.0
        }.filter { it.second > 0.0 }.sortedByDescending { it.second }.map { it.first }
    }
}
