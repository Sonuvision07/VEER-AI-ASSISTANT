package app.shilex.android.memory.layers

import app.shilex.android.assistant.ChatSearch
import app.shilex.android.assistant.Said

/**
 * The completion test: [n] different facts told in old chats (mixed with ordinary chatter), then asked back in other words.
 * Accuracy is how often the right value is in what the search returns; time is per question. The facts are made up here,
 * so it measures the search, not the phone's real chats.
 */
object MemoryBench {
    class Fact(val line: String, val question: String, val answer: String)

    class Result(val facts: Int, val lines: Int, val top1: Int, val top3: Int, val avgMs: Double, val maxMs: Double, val totalMs: Double) {
        val top1Pct get() = 100.0 * top1 / facts
        val top3Pct get() = 100.0 * top3 / facts
        fun summary() = "$facts facts in $lines chat lines: right answer first %.1f%%, within top 3 %.1f%%; per question avg %.2f ms, slowest %.2f ms."
            .format(top1Pct, top3Pct, avgMs, maxMs)
    }

    private val PEOPLE = listOf("Rohan", "Priya", "Amit", "Neha", "Karan", "Sunita", "Vikas", "Anjali", "Deepak", "Pooja", "Manoj", "Ritu", "Sanjay", "Kavita", "Arjun", "Meena", "Rahul", "Sapna", "Nitin", "Geeta", "Ajay", "Lata", "Mohit", "Rekha", "Suresh")
    private val THINGS = listOf(
        "scooter" to listOf("lal", "neela", "kala", "safed", "hara", "peela", "grey", "orange", "maroon", "silver"),
        "birthday" to listOf("3 March", "14 April", "9 June", "21 July", "30 August", "5 October", "12 November", "27 December", "8 January", "16 February"),
        "school" to listOf("Delhi Public", "Saraswati Vidya", "St Marys", "Kendriya", "Modern", "Gyan Bharati", "Sunrise", "Little Flower", "Lotus", "Navodaya"),
        "dukaan" to listOf("Sadar Bazar", "Karol Bagh", "Lajpat Nagar", "Chandni Chowk", "Rohini", "Dwarka", "Pitampura", "Janakpuri", "Saket", "Nehru Place"),
        "naukri" to listOf("engineer", "teacher", "doctor", "accountant", "driver", "designer", "nurse", "lawyer", "pilot", "chef"),
        "shehar" to listOf("Jaipur", "Lucknow", "Pune", "Indore", "Patna", "Bhopal", "Surat", "Nagpur", "Kochi", "Agra"),
        "gaadi" to listOf("Swift", "Creta", "Nexon", "Baleno", "Thar", "Alto", "City", "Venue", "Brezza", "Ertiga"),
        "pasandida khana" to listOf("rajma", "biryani", "paneer", "chole", "dosa", "pizza", "khichdi", "momos", "samosa", "kheer"),
        "dawai ki dukaan" to listOf("Apollo", "Wellness", "MedPlus", "Jan Aushadhi", "Noble", "Fortis", "Care", "Sanjivani", "Lifeline", "Arogya"),
        "kutta" to listOf("Bruno", "Tommy", "Sheru", "Moti", "Rocky", "Max", "Jerry", "Simba", "Coco", "Bholu"),
        "kitab" to listOf("Gita", "Godaan", "Malgudi", "Ramayan", "Panchatantra", "Wings of Fire", "Gunahon Ka Devta", "Madhushala", "Nirmala", "Kamayani"),
        "gym" to listOf("Gold", "Fitness First", "Anytime", "Power House", "Iron", "Cult", "Muscle", "Flex", "Body Shape", "Zenith"),
        "mobile" to listOf("Samsung", "Vivo", "Oppo", "Redmi", "Realme", "iPhone", "OnePlus", "Nokia", "Motorola", "Poco"),
        "bank" to listOf("SBI", "HDFC", "ICICI", "Axis", "PNB", "Canara", "Kotak", "Union", "Baroda", "Yes"),
        "doctor" to listOf("Sharma", "Verma", "Gupta", "Mehta", "Reddy", "Iyer", "Khanna", "Bose", "Nair", "Kapoor"),
        "darzi" to listOf("Gulshan", "Rafiq", "Mohan", "Salim", "Babu", "Imran", "Kishan", "Javed", "Raju", "Shankar"),
        "mandir" to listOf("Hanuman", "Shiv", "Ram", "Krishna", "Durga", "Sai", "Ganesh", "Lakshmi", "Balaji", "Kali"),
        "cricket team" to listOf("Mumbai", "Chennai", "Delhi", "Punjab", "Kolkata", "Gujarat", "Rajasthan", "Hyderabad", "Bangalore", "Lucknow"),
        "recharge" to listOf("299", "349", "479", "599", "719", "839", "999", "1199", "199", "249"),
        "flat" to listOf("A12", "B7", "C21", "D4", "E15", "F9", "G30", "H2", "J18", "K25"),
    )
    private val CHATTER = listOf("aaj mausam kaisa hai", "gaana chala do", "thoda aur tez bolo", "torch on karo", "kitne baje hain", "volume kam karo", "acha theek hai", "dhanyawad", "ab kya karna hai", "batti band kar do")

    /** [n] (up to 500) facts, each told once in a chat line with a reply, plus chatter between them. Deterministic. */
    fun generate(n: Int): Pair<List<Fact>, List<Said>> {
        val facts = ArrayList<Fact>()
        var k = 0
        outer@ for (ti in THINGS.indices) for (pi in PEOPLE.indices) {
            if (facts.size >= n) break@outer
            val (thing, values) = THINGS[ti]
            val value = values[(pi * 3 + ti) % values.size]
            val who = PEOPLE[pi]
            facts += Fact("Mere dost $who ka $thing $value hai", "$who ka $thing kaunsa hai", value)
            k++
        }
        val lines = ArrayList<Said>()
        var t = 1_700_000_000_000L
        facts.forEachIndexed { i, f ->
            lines += Said(true, CHATTER[i % CHATTER.size], t); t += 1000
            lines += Said(false, "Theek hai.", t); t += 1000
            lines += Said(true, f.line, t); t += 1000
            lines += Said(false, "Samajh gaya, yaad rahega.", t); t += 1000
        }
        return facts to lines
    }

    /** Runs every question through [search] (the real chat search by default) and times it. */
    fun run(n: Int = 500, search: (List<Said>, String) -> List<Said> = { lines, q -> ChatSearch.find(lines, q, 3) }): Result {
        val (facts, lines) = generate(n)
        var top1 = 0; var top3 = 0
        var total = 0.0; var max = 0.0
        facts.forEach { f ->
            val start = System.nanoTime()
            val found = search(lines, f.question)
            val ms = (System.nanoTime() - start) / 1e6
            total += ms; if (ms > max) max = ms
            if (found.firstOrNull()?.text?.contains(f.answer) == true) top1++
            if (found.any { it.text.contains(f.answer) }) top3++
        }
        return Result(facts.size, lines.size, top1, top3, total / facts.size, max, total)
    }
}
