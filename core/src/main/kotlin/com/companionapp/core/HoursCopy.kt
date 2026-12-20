package com.companionapp.core

/** Labels for the single routine-hours step, adapted for students and non-workers (repair F-11). */
data class HoursCopy(
    val daysLabel: String,
    val startLabel: String,
    val endLabel: String,
    val phoneLabel: String,
    val note: String,
)

object WorkHoursCopy {
    /** Pure, so the student / non-worker wording can be tested without Compose. */
    fun forCard(card: CharacterCard): HoursCopy {
        val picks = card.picks["work"].orEmpty()
        val text = card.work.lowercase()
        val student = picks.any {
            it.startsWith("work_job_student") || it == "work_job_college_student" ||
                it == "work_job_postgraduate_only" || it == "week_study_kind_college" || it == "week_study_kind_postgraduate"
        } || listOf("student", "college", "university", "school", "studying").any { it in text }
        val works = card.work.isNotBlank() || picks.isNotEmpty()
        return when {
            student -> HoursCopy(
                daysLabel = "College or work days", startLabel = "College or work starts",
                endLabel = "College or work ends", phoneLabel = "Phone while studying or working",
                note = "Leave blank if they don't study or work. These hours seed their routine once; change them later in Routine and hours.",
            )
            works -> HoursCopy(
                daysLabel = "Work days", startLabel = "Work starts", endLabel = "Work ends",
                phoneLabel = "Phone at work",
                note = "Leave Work days blank if they don't work. These hours seed their routine once; change them later in Routine and hours.",
            )
            else -> HoursCopy(
                daysLabel = "Work or study days", startLabel = "Starts", endLabel = "Ends",
                phoneLabel = "Phone while out",
                note = "Leave blank if they don't work or study. These hours seed their routine once; change them later in Routine and hours.",
            )
        }
    }
}
