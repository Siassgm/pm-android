package planner

import java.time.*

private val zone: ZoneId = ZoneId.of("Asia/Tehran")
private val settings = Settings(zone)
private fun at(date: String, time: String = "00:00"): Instant =
    LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)).atZone(zone).toInstant()
private fun local(i: Instant): LocalDateTime = i.atZone(zone).toLocalDateTime()
private val NOW = at("2026-12-10", "09:00")               // Thursday
private val SAT_WED = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY)
private val ALL_DAYS = DayOfWeek.values().toSet()

private fun node(id: String, parent: String? = null, order: Double = 0.0, est: Int? = null, prio: Int? = null,
                 done: Boolean = false, notify: Int? = null) =
    Node(id = id, title = id, parentId = parent, order = order, estimateMin = est, priority = prio,
        doneAt = if (done) NOW else null, notify = notify)
private fun routine(id: String, nodeId: String, days: Set<DayOfWeek>, s: String, e: String,
                    startsOn: String = "2026-11-01", endsOn: String? = null) =
    Routine(id, nodeId, days, LocalTime.parse(s), LocalTime.parse(e), LocalDate.parse(startsOn), endsOn?.let { LocalDate.parse(it) })
private fun entry(id: String, nodeId: String, s: Instant, e: Instant, status: EntryStatus = EntryStatus.PLANNED,
                  routineId: String? = null, modified: Boolean = false, notify: Int? = null, deleted: Boolean = false) =
    TimelineEntry(id, nodeId, s, e, notify, routineId, modified, status, deletedAt = if (deleted) NOW else null)

private var failures = 0
private var passed = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passed++; println("PASS  $name") }
    catch (t: Throwable) { failures++; println("FAIL  $name\n      ${t.message ?: t}") }
}
private fun check(cond: Boolean, msg: () -> String) { if (!cond) throw AssertionError(msg()) }
private fun <T> eq(actual: T, expected: T, what: String = "") =
    check(actual == expected) { "$what expected <$expected> but was <$actual>" }
private fun ids(l: List<EligibleItem>) = l.map { it.node.id }

fun main() {
    // ---- 1-6 eligible list
    test("1 eligible: a plain leaf is eligible") {
        eq(ids(eligible(listOf(node("a")), emptyList(), emptyList(), emptyList(), NOW)), listOf("a"))
    }
    test("2 eligible: parents are not, their undone children are") {
        val ns = listOf(node("p"), node("c1", "p"), node("c2", "p", done = true))
        eq(ids(eligible(ns, emptyList(), emptyList(), emptyList(), NOW)), listOf("c1"))
    }
    test("3 eligible: routine node excluded, its child eligible and grouped under it") {
        val ns = listOf(node("work"), node("report", "work"))
        val r = routine("r1", "work", SAT_WED, "07:00", "14:00")
        val out = eligible(ns, emptyList(), emptyList(), listOf(r), NOW)
        eq(ids(out), listOf("report")); eq(out[0].routineGroupNodeId, "work", "group")
        val gym = listOf(node("gym")) // a childless routine node is excluded too
        eq(eligible(gym, emptyList(), emptyList(), listOf(routine("r2", "gym", SAT_WED, "18:00", "20:00")), NOW).size, 0)
    }
    test("4 eligible: done leaf excluded") {
        eq(eligible(listOf(node("a", done = true)), emptyList(), emptyList(), emptyList(), NOW).size, 0)
    }
    test("5 eligible: dependency") {
        val deps = listOf(Dependency("b", "a"))
        eq(ids(eligible(listOf(node("a"), node("b")), emptyList(), deps, emptyList(), NOW)), listOf("a"))
        eq(ids(eligible(listOf(node("a", done = true), node("b")), emptyList(), deps, emptyList(), NOW)), listOf("b"))
    }
    test("6 eligible: order = priority desc, then null estimate first, then shorter to longer") {
        val ns = listOf(node("P"), node("A", "P", 1.0, est = 10, prio = 1), node("B", "P", 2.0, est = 60, prio = 2),
            node("C", "P", 3.0, est = 20, prio = 2), node("D", "P", 4.0, est = null, prio = 2))
        eq(ids(eligible(ns, emptyList(), emptyList(), emptyList(), NOW)), listOf("D", "C", "B", "A"))
    }
    test("6b eligible: groups by project order before priority") {
        val ns = listOf(node("P1", order = 1.0), node("P2", order = 2.0),
            node("x", "P2", prio = 9), node("y", "P1", prio = 1))
        eq(ids(eligible(ns, emptyList(), emptyList(), emptyList(), NOW)), listOf("y", "x"))
    }
    test("7 carried over: planned past entry shows first; done entry does not") {
        val ns = listOf(node("x", order = 2.0), node("y", order = 1.0), node("z", order = 0.0))
        val es = listOf(
            entry("e1", "x", at("2026-12-09", "10:00"), at("2026-12-09", "11:00")),
            entry("e2", "y", at("2026-12-09", "10:00"), at("2026-12-09", "11:00"), EntryStatus.DONE))
        val out = eligible(ns, es, emptyList(), emptyList(), NOW)
        eq(ids(out), listOf("x", "z", "y")); eq(out[0].carriedOver, true); eq(out[2].carriedOver, false)
    }

    // ---- 8-13 generator
    test("8 generate: Work Sat-Wed 07-14 gives Sat..Wed and none on Thu/Fri") {
        val gen = generate(listOf(routine("w", "work", SAT_WED, "07:00", "14:00")), emptyList(), settings, NOW)
        val w = window(gen, at("2026-12-10"), at("2026-12-17"))
        eq(w.map { local(it.startAt).toLocalDate().toString() },
            listOf("2026-12-12", "2026-12-13", "2026-12-14", "2026-12-15", "2026-12-16"))
        check(w.all { local(it.startAt).toLocalTime() == LocalTime.of(7, 0) && local(it.endAt).toLocalTime() == LocalTime.of(14, 0) }) { "times" }
    }
    test("9 generate: overnight sleep belongs to its start day, found by a window after midnight") {
        val gen = generate(listOf(routine("s", "sleep", ALL_DAYS, "23:00", "06:00")), emptyList(), settings, NOW)
        val w = window(gen, at("2026-12-15"), at("2026-12-15", "12:00"))
        eq(w.size, 1); eq(local(w[0].startAt), LocalDateTime.parse("2026-12-14T23:00")); eq(local(w[0].endAt), LocalDateTime.parse("2026-12-15T06:00"))
    }
    test("9b generate: an overnight entry that started yesterday and still runs is kept") {
        val gen = generate(listOf(routine("s", "sleep", ALL_DAYS, "23:00", "06:00")), emptyList(), settings, at("2026-12-10", "03:00"))
        check(gen.any { local(it.startAt) == LocalDateTime.parse("2026-12-09T23:00") }) { "missing running overnight entry" }
    }
    test("10 generate: idempotent") {
        val rs = listOf(routine("w", "work", SAT_WED, "07:00", "14:00"))
        val first = generate(rs, emptyList(), settings, NOW)
        eq(generate(rs, first, settings, NOW).size, 0)
        eq(first.map { it.id }.toSet().size, first.size, "unique ids")
    }
    test("11 generate: top-up fills to 6 weeks without duplicates") {
        val rs = listOf(routine("d", "daily", ALL_DAYS, "08:00", "09:00"))
        val all = generate(rs, emptyList(), settings, NOW)
        val partial = all.filter { !local(it.startAt).toLocalDate().isAfter(LocalDate.parse("2026-12-20")) }
        eq(needsTopUp(rs, partial, settings, NOW), true, "needs top-up")
        val more = generate(rs, partial, settings, NOW)
        eq(more.maxOf { local(it.startAt).toLocalDate() }, LocalDate.parse("2027-01-21"), "last date")
        eq(more.size, 32, "new entries"); check(more.none { m -> partial.any { it.id == m.id } }) { "duplicates" }
        eq(needsTopUp(rs, all, settings, NOW), false, "full coverage")
    }
    test("12 generate: after a 3-week gap only today onward is created") {
        val rs = listOf(routine("d", "daily", ALL_DAYS, "08:00", "09:00"))
        val old = generate(rs, emptyList(), settings, at("2026-11-02", "09:00")).filter { !local(it.startAt).toLocalDate().isAfter(LocalDate.parse("2026-11-19")) }
        val out = generate(rs, old, settings, NOW)
        check(out.none { local(it.startAt).toLocalDate().isBefore(LocalDate.parse("2026-12-10")) }) { "backfilled the past" }
        eq(out.minOf { local(it.startAt).toLocalDate() }, LocalDate.parse("2026-12-10"), "first date")
    }
    test("13 generate: respects ends_on and starts_on") {
        val out = generate(listOf(routine("d", "daily", ALL_DAYS, "08:00", "09:00", startsOn = "2026-12-12", endsOn = "2026-12-20")), emptyList(), settings, NOW)
        eq(out.minOf { local(it.startAt).toLocalDate() }, LocalDate.parse("2026-12-12"), "first")
        eq(out.maxOf { local(it.startAt).toLocalDate() }, LocalDate.parse("2026-12-20"), "last")
    }

    // ---- 14-17 routine edits
    val gymDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY)
    val gym = routine("g", "gym", gymDays, "18:00", "20:00")
    val gymEntries = generate(listOf(gym), emptyList(), settings, NOW)
    val tue15 = gymEntries.first { local(it.startAt).toLocalDate() == LocalDate.parse("2026-12-15") }
    val movedTue = tue15.copy(startAt = at("2026-12-15", "19:00"), endAt = at("2026-12-15", "21:00"), modified = true)
    val pastGym = entry("past", "gym", at("2026-12-07", "18:00"), at("2026-12-07", "20:00"), routineId = "g")
    val existingGym = gymEntries.filter { it.id != tue15.id } + movedTue + pastGym

    test("14 modified entry survives regeneration") {
        eq(generate(listOf(gym), existingGym, settings, NOW).size, 0, "regenerate")
        val ch = applyRoutineChange("g", gym.copy(start = LocalTime.of(18, 30)), existingGym, settings, NOW)
        check(ch.toUpsert.none { it.id == movedTue.id } && movedTue.id !in ch.toSoftDelete) { "touched the modified entry" }
    }
    test("15 skipped and deleted entries are not recreated") {
        val rs = listOf(routine("w", "work", SAT_WED, "07:00", "14:00"))
        val gen = generate(rs, emptyList(), settings, NOW)
        val wed = gen.first { local(it.startAt).toLocalDate() == LocalDate.parse("2026-12-16") }
        val tue = gen.first { local(it.startAt).toLocalDate() == LocalDate.parse("2026-12-15") }
        val existing = listOf(wed.copy(status = EntryStatus.SKIPPED), tue.copy(deletedAt = NOW))
        val out = generate(rs, existing, settings, NOW)
        check(out.none { it.id == wed.id || it.id == tue.id }) { "recreated a tombstone" }
    }
    test("16 edit from now on: future unmodified entries move, past and modified stay") {
        val ch = applyRoutineChange("g", gym.copy(start = LocalTime.of(18, 30)), existingGym, settings, NOW)
        check(ch.toUpsert.isNotEmpty()) { "nothing changed" }
        check(ch.toUpsert.all { local(it.startAt).toLocalTime() == LocalTime.of(18, 30) }) { "wrong time" }
        check(ch.toUpsert.none { it.id == "past" || it.id == movedTue.id }) { "touched past or modified" }
        check(ch.toUpsert.all { it.id in existingGym.map { e -> e.id } }) { "should update in place, keeping ids" }
        val noTue = applyRoutineChange("g", gym.copy(days = gymDays - DayOfWeek.WEDNESDAY), existingGym, settings, NOW)
        check(noTue.toSoftDelete.isNotEmpty() && noTue.toSoftDelete.all { id -> existingGym.first { it.id == id }.let { local(it.startAt).dayOfWeek == DayOfWeek.WEDNESDAY } }) { "should delete only Wednesdays" }
    }
    test("17 delete routine: future removed, past kept, modified only if confirmed") {
        val a = applyRoutineChange("g", null, existingGym, settings, NOW)
        check("past" !in a.toSoftDelete && movedTue.id !in a.toSoftDelete) { "kept set wrong" }
        eq(a.toSoftDelete.size, gymEntries.size - 1, "future unmodified")
        val b = applyRoutineChange("g", null, existingGym, settings, NOW, includeModified = true)
        check(movedTue.id in b.toSoftDelete && "past" !in b.toSoftDelete) { "includeModified" }
    }

    // ---- 18-19 placement and notifications
    test("18 overlaps: inside Work returns Work, free time returns nothing") {
        val work = entry("w", "work", at("2026-12-12", "07:00"), at("2026-12-12", "14:00"), routineId = "r")
        eq(overlaps(listOf(work), at("2026-12-12", "09:00"), at("2026-12-12", "09:20")).map { it.id }, listOf("w"))
        eq(overlaps(listOf(work), at("2026-12-12", "15:00"), at("2026-12-12", "15:20")).size, 0)
        eq(overlaps(listOf(work.copy(status = EntryStatus.SKIPPED)), at("2026-12-12", "09:00"), at("2026-12-12", "09:20")).size, 0, "skipped")
    }
    test("19 notifications: signed offset, next 24h only, null ignored") {
        val h = { n: Long -> NOW.plus(Duration.ofHours(n)) }
        val es = listOf(
            entry("before", "t", h(2), h(3), notify = -20),
            entry("after", "t", h(2), h(3), notify = 20),
            entry("none", "t", h(2), h(3)),
            entry("far", "t", h(30), h(31), notify = -20),
            entry("passed", "t", NOW.plus(Duration.ofMinutes(10)), h(3), notify = -20),
            entry("done", "t", h(4), h(5), EntryStatus.DONE, notify = 0))
        val out = notificationsDue(es, NOW)
        eq(out.map { it.entryId }, listOf("before", "after"))
        eq(out[0].at, h(2).minus(Duration.ofMinutes(20)), "before at"); eq(out[1].at, h(2).plus(Duration.ofMinutes(20)), "after at")
    }

    // ---- extras from the spec rules
    test("20 snapshot: next 24h, skipped left out, titles attached") {
        val ns = listOf(node("t"))
        val es = listOf(entry("a", "t", NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(2))),
            entry("b", "t", NOW.plus(Duration.ofHours(3)), NOW.plus(Duration.ofHours(4)), EntryStatus.SKIPPED),
            entry("c", "t", NOW.plus(Duration.ofHours(30)), NOW.plus(Duration.ofHours(31))))
        eq(snapshot(es, ns, NOW).map { it.entry.id to it.title }, listOf("a" to "t"))
    }
    test("21 completion offer: last undone child offers the project; not before; not if parent done") {
        val base = (1..5).map { node("t$it", "proj", done = it <= 4) } + node("proj")
        eq(completionOffer(base, "t4"), null, "t5 still undone")
        val allDone = (1..5).map { node("t$it", "proj", done = true) } + node("proj")
        eq(completionOffer(allDone, "t5"), "proj")
        eq(completionOffer(allDone.map { if (it.id == "proj") it.copy(doneAt = NOW) else it }, "t5"), null, "parent done")
        eq(progress(base, "proj"), 4 to 5)
    }
    test("22 placement: default duration is the estimate, entry copies node notify") {
        val n = node("t", est = 45, notify = -10)
        val e = newPlacement(n, at("2026-12-10", "10:20"), NOW)
        eq(Duration.between(e.startAt, e.endAt).toMinutes(), 45L, "duration"); eq(e.notify, -10, "notify")
        eq(Duration.between(newPlacement(node("u"), NOW, NOW).startAt, newPlacement(node("u"), NOW, NOW).endAt).toMinutes(), DEFAULT_DURATION_MIN.toLong())
    }
    test("23 generated entries copy the node's default notify") {
        val out = generate(listOf(routine("m", "meet", setOf(DayOfWeek.TUESDAY), "10:00", "11:00")), emptyList(), settings, NOW, nodes = listOf(node("meet", notify = -15)))
        check(out.isNotEmpty() && out.all { it.notify == -15 }) { "notify not copied" }
    }
    test("24 deterministic id: same routine and date give the same id on any device") {
        val a = generate(listOf(routine("w", "work", SAT_WED, "07:00", "14:00")), emptyList(), settings, NOW)
        val b = generate(listOf(routine("w", "work", SAT_WED, "07:00", "14:00")), emptyList(), settings, at("2026-12-10", "20:00"))
        eq(a.map { it.id }, b.map { it.id })
        eq(uuidV5(java.util.UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "www.example.com").toString(), "2ed6657d-e927-568b-95e1-2665a8aea6a2", "RFC 4122 vector")
    }

    println("\n$passed passed, $failures failed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
