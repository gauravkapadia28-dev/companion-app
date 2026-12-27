package com.companionapp.core

/** One day's calls for one purpose. [usd] includes [pendingUsd], which isn't confirmed yet. */
data class UseSpend(val use: ProviderUse, val calls: Int, val usd: Double, val pendingUsd: Double)

/** What the Keys and spending screens say about roles, keys and charges. Never holds more than a key's last four characters. */
object RoleText {
    fun useLabel(use: ProviderUse): String = when (use) {
        ProviderUse.CHAT -> "Chat"
        ProviderUse.HELP -> "In-app help"
        ProviderUse.SEARCH -> "Looking things up"
        ProviderUse.PICTURES -> "Pictures"
        ProviderUse.CHECK -> "Key and model checks"
    }

    fun handles(role: ProviderRole): String = when (role) {
        ProviderRole.CHAT -> "Replies, memories and planning their day. Pictures use this key too."
        ProviderRole.HELP -> "Profile suggestions and writing help"
    }

    fun receives(role: ProviderRole): String = when (role) {
        ProviderRole.CHAT -> "Receives the messages, memories and profile details each reply or plan needs, including parts of earlier conversations and photos you send."
        ProviderRole.HELP -> "Receives your request and the profile text it needs. Never your chats, summaries or memories."
    }

    fun summary(roles: ProviderRoles, role: ProviderRole): String {
        val a = roles.assignment(role) ?: return "Choose later"
        val name = ProviderServices.byId(a.service)?.name ?: "A service this version doesn't know"
        return roles.lastFour(a.keyId)?.let { "$name · ${ending(it)}" } ?: "$name · the key isn't on this phone"
    }

    fun ending(lastFour: String): String = "ends in …$lastFour"

    fun keyUses(roles: ProviderRoles, keyId: String): String = when {
        keyId == ProviderRoles.SEARCH_KEY -> "Search only"
        else -> roles.usesOf(keyId).takeIf { it.isNotEmpty() }?.joinToString(" and ", "Used for ") { it.title } ?: "Not used at the moment"
    }

    /** What removing this key would stop. */
    fun removing(roles: ProviderRoles, keyId: String): String = when {
        keyId == ProviderRoles.SEARCH_KEY -> "Looking things up will stop until you add another key."
        else -> roles.usesOf(keyId).takeIf { it.isNotEmpty() }
            ?.joinToString(" and ", postfix = " will stop until you choose another key.") { it.title } ?: "Nothing uses this key at the moment."
    }

    /** Saved keys of [service] that [role] could switch to without a new check. */
    fun offered(roles: ProviderRoles, role: ProviderRole, service: ProviderService): List<SavedKey> =
        if (service.problem(role.use) != null) emptyList()
        else roles.savedKeys().filter { it.service == service.id && it.id != roles.assignment(role)?.keyId }

    /** How a check ended, or null when it was cancelled. */
    fun outcome(o: KeyPromotion.Outcome, hadKey: Boolean): String? {
        val kept = if (hadKey) " Your previous key is still in use." else ""
        return when (o) {
            is KeyPromotion.Outcome.Promoted -> KeyCheckText.summary(o.check)
            is KeyPromotion.Outcome.Refused -> KeyCheckText.summary(o.check) + kept
            is KeyPromotion.Outcome.SaveFailed -> "Couldn't save the new key.$kept"
            is KeyPromotion.Outcome.Stale -> "This was changed somewhere else while the key was being checked, so the check changed nothing."
            is KeyPromotion.Outcome.Abandoned -> null
        }
    }

    /** What to show when a call never left the phone, or null for any other failure. */
    fun callProblem(e: Throwable): String? = when (e) {
        is NoProviderException -> e.message?.let { it.trimEnd('.') + "." }
        is CapReachedException -> "Today's cap of $" + "%.2f".format(e.cap) + " is reached. It resets at midnight."
        else -> null
    }

    /** Today's calls by purpose. Logs from before purposes were kept are sorted by their job. */
    fun spendByUse(log: List<CostEntry>, held: List<HeldCharge>, since: Long): List<UseSpend> {
        val done = log.filter { it.at >= since }.groupBy(::useOf)
        val waiting = held.map { it.entry }.groupBy(::useOf)
        return ProviderUse.entries.filter { it in done || it in waiting }.map { use ->
            val pending = waiting[use].orEmpty()
            val pendingUsd = pending.sumOf { it.costUsd }
            UseSpend(use, done[use].orEmpty().size + pending.size, done[use].orEmpty().sumOf { it.costUsd } + pendingUsd, pendingUsd)
        }
    }

    fun useOf(c: CostEntry): ProviderUse = ProviderUse.entries.firstOrNull { it.id == c.purpose } ?: JobRoles.useOf(c.job)

    /** "2 charges still being checked, up to $0.05", or null when there are none. */
    fun pending(held: List<HeldCharge>): String? = if (held.isEmpty()) null
        else "${held.size} ${if (held.size == 1) "charge" else "charges"} still being checked, up to $" + "%.2f".format(held.sumOf { it.entry.costUsd })
}
