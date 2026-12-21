import Foundation

/// The app keeps every date of a trip as that day's midnight in UTC, so a day is the same day wherever the phone is.
/// "Today" is then the day it is where the phone is, written that way; the day it is in UTC was a day off in the evening
/// west of Greenwich (tracking stopped on the trip's last evening) and in the first hours of the day east of it.
nonisolated enum Today {
    static func at(_ now: Date, in zone: TimeZone) -> Date {
        // Always our own calendar: a phone may count its years another way.
        var here = Calendar(identifier: .gregorian)
        here.timeZone = zone
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        return utc.date(from: here.dateComponents([.year, .month, .day], from: now)) ?? utc.startOfDay(for: now)
    }

    static var date: Date { at(Date(), in: .current) }
}
