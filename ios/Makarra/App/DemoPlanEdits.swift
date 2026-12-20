#if DEBUG
import Foundation

/// Canned plan-editing data for the screenshot scenes: an active Trainingsplan, a routine, units
/// of the current and next week, and the capability probe. Reads answer fixed bodies; the series
/// preview echoes a change of the demo's weekdays, with a conflict in the conflict scene.
struct DemoPlanEdits: Sendable {
    static let shared = DemoPlanEdits()

    private static let notFound = #"{"error":{"code":"not_found","message":"Not in the demo."}}"#

    private var isPlanDemo: (DemoLaunch) -> Bool {
        { $0 == .planEdits || $0 == .planEditsConflict }
    }

    private var today: CalendarDate { CalendarDate.today(now: Date()) ?? Self.fallback }

    private static let fallback: CalendarDate = {
        guard let date = CalendarDate(year: 1970, month: 1, day: 1) else {
            preconditionFailure("1970-01-01 is a valid date")
        }
        return date
    }()

    private var todayWeekday: Int { PlanWeek.containing(today).weekday(of: today)?.rawValue ?? 1 }

    private var monday: CalendarDate { today.isoWeekStart }

    private func day(_ offset: Int) -> String {
        today.adding(days: offset)?.description ?? today.description
    }

    private func nextWeek(_ weekday: Int) -> String { nextWeekDay(weekday).description }

    private func thisWeek(_ weekday: Int) -> String { thisWeekDay(weekday).description }

    private func nextWeekDay(_ weekday: Int) -> CalendarDate {
        monday.adding(days: 7 + weekday - 1) ?? monday
    }

    private func thisWeekDay(_ weekday: Int) -> CalendarDate {
        monday.adding(days: weekday - 1) ?? monday
    }

    // MARK: - Reads

    func body(path: String, demo: DemoLaunch) -> String? {
        guard isPlanDemo(demo) else { return nil }
        switch path {
        case "/api/plan-editing":
            return #"{"plan_editing":{"version":1,"start":true,"cancel":true,"move":true,"edit_exercises":true,"series_preview":true,"series_apply":true,"week_scope":true,"revision":"updated_at"}}"#
        case "/api/plans":
            return #"{"plans":[\#(pastMon), \#(pastWed), \#(pastFri), \#(runB), \#(runC), \#(runD), \#(routinePlan), \#(manualPlan)]}"#
        case "/api/templates":
            return #"{"templates":[\#(routine)]}"#
        case "/api/program-runs/current":
            return #"{"run":\#(run)}"#
        case "/api/program-runs":
            return #"{"runs":[\#(run)]}"#
        case "/api/programs":
            return #"{"programs":[\#(program)]}"#
        default:
            return nil
        }
    }

    // MARK: - Writes

    func answer(_ request: URLRequest, demo: DemoLaunch) -> (status: Int, body: String)? {
        guard isPlanDemo(demo) else { return nil }
        let segments = (request.url?.path() ?? "").split(separator: "/").map(String.init)
        let method = request.httpMethod ?? "GET"
        switch (method, segments) {
        case ("POST", ["api", "plan-series", "preview"]):
            let body = jsonObject(request.httpBody)
            return (200, #"{"preview":\#(preview(body: body, conflict: demo == .planEditsConflict))}"#)
        case ("POST", ["api", "plan-series", "apply"]):
            return (200, #"{"applied":\#(applied)}"#)
        case ("PATCH", let parts) where parts.count == 3 && parts[0] == "api" && parts[1] == "plans":
            return (200, plan(id: parts[2], title: "Ganzkörper B", day: nextWeek(2), run: "run-demo", session: 9))
        case ("POST", let parts) where parts.count == 4 && parts[0] == "api" && parts[1] == "plans"
            && (parts[3] == "start" || parts[3] == "cancel"):
            return (200, runB)
        default:
            return nil
        }
    }

    // MARK: - Plans

    private func plan(id: String, title: String, day: String, run: String? = nil, session: Int? = nil, requestID: String? = nil) -> String {
        let runFields = run.map { #""program_run_id":"\#($0)","program_session":\#(session ?? 1),"# } ?? ""
        let request = requestID.map { #""client_request_id":"\#($0)","# } ?? #""client_request_id":null,"#
        let origin: String = if let run {
            #""origin":{"kind":"program","program_run_id":"\#(run)","origin_on":"\#(day)","origin_weekday":1,"moved":false},"#
        } else if requestID != nil {
            #""origin":{"kind":"routine","template_id":"t-demo","origin_on":"\#(day)","origin_weekday":2,"moved":false},"#
        } else {
            #""origin":{"kind":"manual","origin_on":"\#(day)","origin_weekday":4,"moved":false},"#
        }
        return #"""
        {"id":"\#(id)",\#(request)"planned_on":"\#(day)","title":"\#(title)","notes":null,"status":"planned","session_id":null,\#(runFields)\#(origin)
         "started_at":null,"cancelled_at":null,"edited_at":null,
         "exercises":[
          {"id":"\#(id)-e1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","position":1,"notes":null,"superset":null,"warmup_sets":[],
           "sets":[{"id":"\#(id)-s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null},
                   {"id":"\#(id)-s2","set_number":2,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null},
                   {"id":"\#(id)-s3","set_number":3,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}],
           "exercise_measure":"reps","exercise_equipment":"barbell"},
          {"id":"\#(id)-e2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","position":2,"notes":null,"superset":null,"warmup_sets":[],
           "sets":[{"id":"\#(id)-s4","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":30,"distance_m":null,"level":null},
                   {"id":"\#(id)-s5","set_number":2,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":45,"distance_m":null,"level":null}],
           "exercise_measure":"time"}],
         "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-15T08:00:00.000Z"}
        """#
    }

    private var pastMon: String { plan(id: "p-past-mon", title: "Ganzkörper A", day: thisWeek(1), run: "run-demo", session: 5) }
    private var pastWed: String { plan(id: "p-past-wed", title: "Ganzkörper B", day: thisWeek(3), run: "run-demo", session: 6) }
    private var pastFri: String { plan(id: "p-past-fri", title: "Ganzkörper A", day: thisWeek(5), run: "run-demo", session: 7) }
    private var runB: String { plan(id: "p-run-b", title: "Ganzkörper B", day: nextWeek(1), run: "run-demo", session: 9) }
    private var runC: String { plan(id: "p-run-c", title: "Ganzkörper A", day: nextWeek(3), run: "run-demo", session: 10) }
    private var runD: String { plan(id: "p-run-d", title: "Ganzkörper B", day: nextWeek(5), run: "run-demo", session: 11) }
    private var routinePlan: String { plan(id: "p-routine", title: "Mobilität", day: nextWeek(2), requestID: "routine:t-demo:\(nextWeek(2))") }
    private var manualPlan: String { plan(id: "p-manual", title: "Oberkörper A", day: nextWeek(4)) }

    // MARK: - Run and routine

    private var run: String {
        #"""
        {"id":"run-demo","client_request_id":"run-1","program_id":"program-ganzkoerper","title":"Ganzkörper A/B","status":"active",
         "weekdays":[1,3,5],"progressive":true,"sessions_per_week":3,"weeks":8,"deload_week":null,
         "sessions_done":8,"sessions_total":24,"started_on":"\#(thisWeek(1))","finished_on":null,
         "next":{"number":9,"week":3,"workout_title":"Ganzkörper B","deload":false,"plan_id":"p-run-b","planned_on":"\#(nextWeek(1))"},
         "workouts":[{"title":"Ganzkörper A","exercise_ids":["barbell-bench-press-medium-grip"]},{"title":"Ganzkörper B","exercise_ids":["barbell-bench-press-medium-grip"]}],
         "exercises":[{"exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","sets":3,"reps":8,"rest_seconds":120,
            "duration_s":null,"main":true,"progression":{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10},
            "start_weight_kg":50,"weight_kg":60,"last_lifted_kg":60,"fail_streak":0}],
         "summary":null,"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-15T08:00:00.000Z"}
        """#
    }

    private var routine: String {
        #"""
        {"id":"t-demo","client_request_id":"routine-1","title":"Mobilität","notes":null,"weekdays":[2,4],"weights":"fixed","paused":false,
         "exercises":[{"id":"t-demo-e1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","position":1,"notes":null,"superset":null,"warmup_sets":[],
           "sets":[{"id":"t-demo-s1","set_number":1,"reps":10,"weight_kg":20,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null}],"exercise_measure":"reps"}],
         "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-15T08:00:00.000Z"}
        """#
    }

    private var program: String {
        #"""
        {"id":"program-ganzkoerper","builtin":true,"client_request_id":null,"title":"Ganzkörper","description":"Drei Einheiten die Woche.",
         "display_title":"Ganzkörper","display_description":"Drei Einheiten die Woche.","experience":"beginner","equipment":"gym",
         "sessions_per_week":3,"weeks":8,"deload_week":null,"deload_load_percent":70,"next_program_id":null,"categories":["gym"],"requires":["barbell"],
         "workouts":[{"id":"program-ganzkoerper-w1","position":1,"title":"Ganzkörper A","display_title":"Ganzkörper A","estimated_minutes":30,"exercises":[]}],
         "created_at":"2026-01-01T00:00:00.000Z","updated_at":"2026-01-01T00:00:00.000Z"}
        """#
    }

    // MARK: - Series preview

    /// The answer follows the request: the same weekday remap over this week's units for a week
    /// scope, over next week's for a permanent change, with explicit skips and real collisions.
    private func preview(body: [String: Any], conflict: Bool) -> String {
        let isWeek = body["week_start"] is String
        let change = body["change"] as? [String: Any] ?? [:]
        let requested = (change["weekdays"] as? [Int]) ?? [1, 3, 5]
        let days = requested.isEmpty ? [1, 3, 5] : requested
        let skips = (body["skip_plan_ids"] as? [String]) ?? []

        let units: [(id: String, title: String, origin: Int, number: Int, day: CalendarDate)] = isWeek
            ? [
                ("p-past-mon", "Ganzkörper A", 1, 5, thisWeekDay(1)),
                ("p-past-wed", "Ganzkörper B", 3, 6, thisWeekDay(3)),
                ("p-past-fri", "Ganzkörper A", 5, 7, thisWeekDay(5)),
            ]
            : [
                ("p-run-b", "Ganzkörper B", 1, 9, nextWeekDay(1)),
                ("p-run-c", "Ganzkörper A", 3, 10, nextWeekDay(3)),
                ("p-run-d", "Ganzkörper B", 5, 11, nextWeekDay(5)),
            ]

        var rows: [String] = []
        if !isWeek {
            rows.append(entry("p-past-mon", "keep", "today", day(0), day(0), todayWeekday, todayWeekday, "Ganzkörper A", 5))
        }
        var occupied: [String: String] = [:]
        var conflicts: [String] = []
        for (index, unit) in units.enumerated() {
            let targetWeekday = days[min(index, days.count - 1)]
            let target = isWeek ? thisWeekDay(targetWeekday) : nextWeekDay(targetWeekday)
            if isWeek, skips.contains(unit.id) {
                rows.append(entry(unit.id, "skip", "explicit", unit.day.description, unit.day.description, unit.origin, unit.origin, unit.title, unit.number))
                continue
            }
            let unchanged = target == unit.day
            rows.append(entry(unit.id, unchanged ? "keep" : "move", unchanged ? "unchanged" : "weekday_changed",
                              unit.day.description, target.description, unit.origin, targetWeekday, unit.title, unit.number))
            if let first = occupied[target.description] {
                conflicts.append(#"{"plan_id":"\#(unit.id)","reason":"duplicate_target","target_on":"\#(target)","occupied_by":"\#(first)"}"#)
            } else {
                occupied[target.description] = unit.id
            }
        }
        if conflict, !isWeek, let first = days.first {
            conflicts.append(#"{"plan_id":"p-run-b","reason":"target_occupied","target_on":"\#(nextWeek(first))","occupied_by":"p-routine"}"#)
        }

        let moves = rows.filter { $0.contains("\"action\":\"move\"") }.count
        let editsCount = rows.filter { $0.contains("\"action\":\"edit\"") }.count
        let keeps = rows.filter { $0.contains("\"action\":\"keep\"") }.count
        let summary = #"{"move":\#(moves),"edit":\#(editsCount),"keep":\#(keeps),"create":0,"conflicts":\#(conflicts.count)}"#
        return #"""
        {"source":{"kind":"program","id":"run-demo","title":"Ganzkörper A/B"},
         "change":\#(changeJSON(weekdays: days)),
         "week_start":\#(isWeek ? #""\#(body["week_start"] as? String ?? "null")""# : "null"),
         "skip_plan_ids":[\#(skips.map { "\"\($0)\"" }.joined(separator: ","))],
         "revision":"demo-revision-1","today":"\#(day(0))",
         "entries":[\#(rows.joined(separator: ","))],"creates":[],
         "conflicts":[\#(conflicts.joined(separator: ","))],"summary":\#(summary)}
        """#
    }

    private func entry(_ id: String, _ action: String, _ reason: String, _ from: String, _ to: String,
                       _ fromWeekday: Int, _ toWeekday: Int, _ title: String, _ number: Int) -> String {
        #"{"plan_id":"\#(id)","action":"\#(action)","reason":"\#(reason)","from_on":"\#(from)","to_on":"\#(to)","from_weekday":\#(fromWeekday),"to_weekday":\#(toWeekday),"title":"\#(title)","program_session":\#(number)}"#
    }

    private func changeJSON(weekdays: [Int]) -> String {
        let days = weekdays.isEmpty ? [1, 3, 5] : weekdays
        return #"{"kind":"weekdays","weekdays":[\#(days.map(String.init).joined(separator: ","))]}"#
    }

    private func jsonObject(_ data: Data?) -> [String: Any] {
        guard let data, let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
        return object
    }

    private var applied: String {
        #"""
        {"source":{"kind":"program","id":"run-demo","title":"Ganzkörper A/B"},
         "change":{"kind":"weekdays","weekdays":[2,4]},"revision":"demo-revision-1",
         "moved":[{"plan_id":"p-run-b","from_on":"\#(nextWeek(1))","to_on":"\#(nextWeek(2))"}],"edited":[],
         "skipped":[],"kept":[{"plan_id":"p-past-mon","reason":"today"},{"plan_id":"p-run-c","reason":"started"}],
         "created":[],"source_updated_at":"2026-12-20T18:00:00.000Z","plans":[]}
        """#
    }
}

#endif
