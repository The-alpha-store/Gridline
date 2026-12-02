package com.willkez.sheets.data

/**
 * Student starter workbooks. Each is just cell inputs (typed exactly as a person would type them, so formulas
 * work) plus the header range to make bold. They are applied with engine commands, never by touching the model.
 */
data class Template(
    val id: String,
    val name: String,
    val subtitle: String,
    val cells: List<Pair<String, String>>,
    val headerRange: String? = null,
)

private fun table(vararg rows: List<String>): List<Pair<String, String>> = buildList {
    rows.forEachIndexed { r, row ->
        row.forEachIndexed { c, v -> if (v.isNotEmpty()) add("${'A' + c}${r + 1}" to v) }
    }
}

val TEMPLATES: List<Template> = listOf(
    Template("blank", "Blank sheet", "Start from scratch", emptyList()),
    Template(
        "budget", "Budget", "Planned vs actual",
        table(
            listOf("Item", "Planned", "Actual", "Difference"),
            listOf("Rent", "400", "400", "=B2-C2"),
            listOf("Food", "150", "170", "=B3-C3"),
            listOf("Transport", "40", "35", "=B4-C4"),
            listOf("Books", "60", "45", "=B5-C5"),
            listOf("Fun", "50", "80", "=B6-C6"),
            listOf("Total", "=SUM(B2:B6)", "=SUM(C2:C6)", "=SUM(D2:D6)"),
        ),
        "A1:D1",
    ),
    Template(
        "gradebook", "Gradebook", "Marks and averages",
        table(
            listOf("Student", "Test 1", "Test 2", "Project", "Average"),
            listOf("Student 1", "", "", "", "=IFERROR(AVERAGE(B2:D2),\"\")"),
            listOf("Student 2", "", "", "", "=IFERROR(AVERAGE(B3:D3),\"\")"),
            listOf("Student 3", "", "", "", "=IFERROR(AVERAGE(B4:D4),\"\")"),
            listOf("Student 4", "", "", "", "=IFERROR(AVERAGE(B5:D5),\"\")"),
            listOf("Student 5", "", "", "", "=IFERROR(AVERAGE(B6:D6),\"\")"),
            listOf("Class average", "=IFERROR(AVERAGE(B2:B6),\"\")", "=IFERROR(AVERAGE(C2:C6),\"\")", "=IFERROR(AVERAGE(D2:D6),\"\")", "=IFERROR(AVERAGE(E2:E6),\"\")"),
        ),
        "A1:E1",
    ),
    Template(
        "timetable", "Timetable", "Week at a glance",
        table(
            listOf("Period", "Mon", "Tue", "Wed", "Thu", "Fri"),
            listOf("Period 1"), listOf("Period 2"), listOf("Period 3"),
            listOf("Lunch"),
            listOf("Period 4"), listOf("Period 5"), listOf("Period 6"),
        ),
        "A1:F1",
    ),
    Template(
        "planner", "Study planner", "Goals, due dates, hours",
        table(
            listOf("Subject", "Task", "Due", "Hours", "Done"),
            listOf("Maths", "Chapter 4 exercises", "", "2", ""),
            listOf("Science", "Lab report", "", "3", ""),
            listOf("English", "Essay draft", "", "4", ""),
            listOf("", "", "Total hours", "=SUM(D2:D4)", ""),
        ),
        "A1:E1",
    ),
    Template(
        "expenses", "Group expenses", "Who owes what",
        table(
            listOf("Paid by", "What", "Amount"),
            listOf("Sam", "Groceries", "42"),
            listOf("Alex", "Pizza", "28"),
            listOf("Sam", "Tickets", "60"),
            listOf("", "Total", "=SUM(C2:C4)"),
            listOf("", "People", "3"),
            listOf("", "Each pays", "=C5/C6"),
        ),
        "A1:C1",
    ),
)
