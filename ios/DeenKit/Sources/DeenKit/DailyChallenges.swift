import Foundation

/// The kinds of daily challenge; each day draws three different ones at random (as on Android).
public enum ChallengeKind: String, Codable, CaseIterable, Sendable {
    case dua, quran, tasbih, adhkar, prayers, hadith, sunnah
}

/// The tasbih's built-in phrases (as on Android).
public enum TasbihDhikr: String, CaseIterable, Identifiable, Sendable {
    case subhanallah, alhamdulillah, allahuakbar, tahlil, istighfar, subhanallahi_wabihamdihi, hawqala, salawat

    public var id: String { rawValue }

    public var arabic: String {
        switch self {
        case .subhanallah: return "سُبْحَانَ اللَّهِ"
        case .alhamdulillah: return "الْحَمْدُ لِلَّهِ"
        case .allahuakbar: return "اللَّهُ أَكْبَرُ"
        case .tahlil: return "لَا إِلَهَ إِلَّا اللَّهُ"
        case .istighfar: return "أَسْتَغْفِرُ اللَّهَ"
        case .subhanallahi_wabihamdihi: return "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ"
        case .hawqala: return "لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ"
        case .salawat: return "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ"
        }
    }

    public var english: String {
        switch self {
        case .subhanallah: return "Glory be to Allah"
        case .alhamdulillah: return "Praise be to Allah"
        case .allahuakbar: return "Allah is the Greatest"
        case .tahlil: return "There is no god but Allah"
        case .istighfar: return "I seek Allah's forgiveness"
        case .subhanallahi_wabihamdihi: return "Glory and praise be to Allah"
        case .hawqala: return "No power or strength except through Allah"
        case .salawat: return "Blessings and peace upon our Prophet Muhammad"
        }
    }
}

/// Everyday sunnah acts; the raw value is the end of the string key (feature_adhkar_sunnah_…).
public enum SunnahAct: String, CaseIterable, Sendable {
    case duha, witr, fajr, charity, kinship
    case kindWord = "kind_word"
    case duaForOthers = "dua_for_others"
}

/// What the daily Quran challenge asks to read.
public enum QuranReading: Equatable, Sendable {
    case surah(Int)
    case ayatAlKursi, endOfAlBaqarah, firstTenOfAlKahf, threeQuls
    /// Madani pages, carrying on from where the reader last stopped.
    case pages(Int)

    /// Where the reading starts; nil for pages.
    public var start: QuranPosition? {
        switch self {
        case .surah(let number): return QuranPosition(surah: number, ayah: 1)
        case .ayatAlKursi: return QuranPosition(surah: 2, ayah: 255)
        case .endOfAlBaqarah: return QuranPosition(surah: 2, ayah: 285)
        case .firstTenOfAlKahf: return QuranPosition(surah: 18, ayah: 1)
        case .threeQuls: return QuranPosition(surah: 112, ayah: 1)
        case .pages: return nil
        }
    }
}

public struct TasbihGoal: Hashable, Sendable {
    public let dhikr: TasbihDhikr
    public let count: Int
}

/// Picks each day's challenges with the date as the seed, exactly as Android's DailyChallengePicker: the
/// same day has the same three on every phone, and the next day brings a new draw.
public enum DailyChallengePicker {
    public static let perDay = 3

    /// How often each kind comes up, relative to the others.
    private static let weights: [(kind: ChallengeKind, weight: Int)] = [
        (.dua, 3), (.quran, 3), (.tasbih, 3), (.adhkar, 2), (.sunnah, 2), (.prayers, 1), (.hadith, 1)
    ]

    /// Adhkar whose duas make a good challenge (said by anyone, any day).
    private static let duaCategories: Set<String> = ["morning", "evening", "after_prayer", "sleep", "waking", "home", "mosque", "wudu"]
    private static let adhkarSets = ["morning", "evening", "after_prayer", "sleep"]
    private static let readings: [QuranReading] = [
        .surah(67), .surah(32), .surah(36), .surah(55), .surah(56), .surah(78), .surah(87), .surah(76), .surah(73),
        .ayatAlKursi, .endOfAlBaqarah, .firstTenOfAlKahf, .threeQuls, .pages(2), .pages(4), .pages(5)
    ]
    private static let kindsSalt = 101

    public static func kinds(on day: LocalDay) -> [ChallengeKind] {
        var random = generator(day, salt: kindsSalt)
        var left = weights
        return (0..<perDay).map { _ in
            var roll = random.next(below: left.reduce(0) { $0 + $1.weight })
            let index = left.firstIndex { entry in
                if roll < entry.weight { return true }
                roll -= entry.weight
                return false
            } ?? 0
            return left.remove(at: index).kind
        }
    }

    /// Fridays always have Al-Kahf.
    public static func quran(on day: LocalDay) -> QuranReading {
        day.weekday == 6 ? .surah(18) : pick(readings, day, .quran)
    }

    public static func sunnah(on day: LocalDay) -> SunnahAct { pick(SunnahAct.allCases, day, .sunnah) }

    /// The day's tasbih challenge, if it has one.
    public static func tasbih(on day: LocalDay) -> TasbihGoal? {
        guard kinds(on: day).contains(.tasbih) else { return nil }
        var random = generator(day, salt: ordinal(.tasbih))
        let dhikr = TasbihDhikr.allCases[random.next(below: TasbihDhikr.allCases.count)]
        return TasbihGoal(dhikr: dhikr, count: [33, 100][random.next(below: 2)])
    }

    /// The id of the day's set of adhkar to finish, if it has one.
    public static func adhkar(on day: LocalDay) -> String? {
        kinds(on: day).contains(.adhkar) ? pick(adhkarSets, day, .adhkar) : nil
    }

    /// A short dua (said at most three times) from the everyday adhkar.
    public static func dua(on day: LocalDay, from adhkar: [AdhkarCategory]) -> (category: AdhkarCategory, dhikr: Dhikr)? {
        let pool = adhkar.filter { duaCategories.contains($0.id) }.flatMap { category in
            category.items.filter { $0.text != nil && !$0.isQuran && $0.count <= 3 }.map { (category: category, dhikr: $0) }
        }
        return pool.isEmpty ? nil : pick(pool, day, .dua)
    }

    private static func pick<T>(_ items: [T], _ day: LocalDay, _ kind: ChallengeKind) -> T {
        var random = generator(day, salt: ordinal(kind))
        return items[random.next(below: items.count)]
    }

    private static func ordinal(_ kind: ChallengeKind) -> Int { ChallengeKind.allCases.firstIndex(of: kind)! }

    private static func generator(_ day: LocalDay, salt: Int) -> KotlinRandom {
        let epochDay = LocalDay(year: 1970, month: 1, day: 1).days(until: day)
        return KotlinRandom(seed: Int64(epochDay * 7_919 + salt * 104_729))
    }
}

/// Kotlin's seeded Random (xorwow), so both apps draw the same.
struct KotlinRandom {
    private var x: UInt32
    private var y: UInt32
    private var z: UInt32 = 0
    private var w: UInt32 = 0
    private var v: UInt32
    private var addend: UInt32

    init(seed: Int64) {
        x = UInt32(truncatingIfNeeded: seed)
        y = UInt32(truncatingIfNeeded: seed >> 32)
        v = ~x
        addend = (x << 10) ^ (y >> 4)
        for _ in 0..<64 { _ = nextBits() }
    }

    private mutating func nextBits() -> UInt32 {
        var t = x ^ (x >> 2)
        (x, y, z) = (y, z, w)
        w = v
        t = (t ^ (t << 1)) ^ v ^ (v << 4)
        v = t
        addend &+= 362_437
        return t &+ addend
    }

    /// 0..<[bound].
    mutating func next(below bound: Int) -> Int {
        let n = Int32(bound)
        if n & (n - 1) == 0 {
            return Int(nextBits() >> (32 - n.trailingZeroBitCount))
        }
        while true {
            let bits = Int32(nextBits() >> 1)
            let value = bits % n
            // Rejects the uneven tail, as Kotlin does (its check is an Int overflow).
            if bits &- value &+ (n - 1) >= 0 { return Int(value) }
        }
    }
}

/// The daily challenges' streak: days on which all of that day's challenges were done.
public enum ChallengeStreak {
    public typealias Done = [LocalDay: Set<ChallengeKind>]

    public static func complete(_ done: Done, _ day: LocalDay) -> Bool { (done[day]?.count ?? 0) >= DailyChallengePicker.perDay }

    /// Days in a row, ending today, or yesterday while today is still in progress.
    public static func current(_ done: Done, today: LocalDay) -> Int {
        var day = complete(done, today) ? today : today.adding(days: -1)
        var count = 0
        while complete(done, day) {
            count += 1
            day = day.adding(days: -1)
        }
        return count
    }

    /// The longest run ever recorded.
    public static func best(_ done: Done) -> Int {
        var best = 0, run = 0
        var previous: LocalDay?
        for day in done.keys.filter({ complete(done, $0) }).sorted() {
            run = previous == day.adding(days: -1) ? run + 1 : 1
            best = max(best, run)
            previous = day
        }
        return best
    }
}
