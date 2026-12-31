import Foundation

/// A verse found by searching: its text, and the English meaning when that is what matched.
public struct VerseMatch: Identifiable, Sendable {
    public let position: QuranPosition
    public let text: String
    public let meaning: String?

    public var id: QuranPosition { position }
}

/// Every verse with the letters its spelling shares with everyday Arabic, for searching (as on Android).
public struct VerseIndex: Sendable {
    private let verses: [(ayah: Ayah, skeleton: String)]

    public init(quran: Quran) {
        verses = quran.surahs.flatMap { quran.ayahs(of: $0.number) }.map { ($0, Self.skeleton($0.text)) }
    }

    /// Verses containing [query]: in the Arabic, or in the English meaning ([meanings]: surah → verse → text).
    public func search(_ query: String, meanings: [Int: [Int: String]], limit: Int) -> [VerseMatch] {
        let arabic = query.unicodeScalars.contains { (0x0600...0x06FF).contains($0.value) }
        let needle = arabic ? Self.skeleton(query) : query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard needle.count >= 2 else { return [] }
        var found: [VerseMatch] = []
        for (ayah, skeleton) in verses where found.count < limit {
            let meaning = arabic ? nil : meanings[ayah.surah]?[ayah.number]
            if arabic ? skeleton.contains(needle) : meaning?.lowercased().contains(needle) == true {
                found.append(VerseMatch(position: QuranPosition(surah: ayah.surah, ayah: ayah.number), text: ayah.text, meaning: meaning))
            }
        }
        return found
    }

    /// What the Uthmani spelling and everyday spelling have in common, so typing العالمين finds ٱلْعَـٰلَمِينَ and
    /// الصلاة finds ٱلصَّلَوٰةَ: long alifs are often unwritten in the mushaf, so alif and hamza are left out of both.
    static func skeleton(_ text: String) -> String {
        // The mushaf writes "the night" with one lam.
        let everyday = text
            .replacingOccurrences(of: "\u{0671}\u{0644}[\u{064E}\u{0651}]{2}\u{064A}\u{0652}\u{0644}", with: "الليل", options: .regularExpression)
            .replacingOccurrences(of: "\u{06E7}", with: "\u{064A}", options: .literal)
            .replacingOccurrences(of: "\u{0648}\u{0670}|\u{0649}\u{0670}(?=\\p{L})", with: "\u{0627}", options: .regularExpression)
        let joined = (" " + letters(everyday)).replacingOccurrences(of: " يا ", with: " يا").dropFirst()
        return String(String.UnicodeScalarView(joined.unicodeScalars.filter { $0 != "\u{0627}" && $0 != "\u{0621}" }))
    }

    /// Bare letters and single spaces: no vowel marks, one form of alif, ya and ta marbuta.
    private static func letters(_ text: String) -> String {
        var out = String.UnicodeScalarView()
        for scalar in text.unicodeScalars {
            switch scalar.value {
            case 0x0610...0x061A, 0x064B...0x065F, 0x0670, 0x06D6...0x06ED, 0x0640: continue
            case 0x0623, 0x0625, 0x0622, 0x0671: out.append("\u{0627}")
            case 0x0649, 0x0626: out.append("\u{064A}")
            case 0x0629: out.append("\u{0647}")
            case 0x0624: out.append("\u{0648}")
            default:
                if CharacterSet.alphanumerics.contains(scalar) {
                    out.append(scalar)
                } else if let last = out.last, last != " " {
                    out.append(" ")
                }
            }
        }
        if out.last == " " { out.removeLast() }
        return String(out)
    }
}
