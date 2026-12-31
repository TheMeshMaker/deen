import DeenKit
import SwiftUI

/// Today's challenges (three, drawn at random each day), ticked off here or by themselves when done
/// elsewhere (a tasbih round, a set of adhkar, the five prayers), with the streak of days all were done.
struct DailyChallengesCard: View {
    let categories: [AdhkarCategory]

    var body: some View {
        // A new draw at midnight, even if the app stays open.
        TimelineView(.everyMinute) { context in
            ChallengesOfTheDay(categories: categories, today: .today(in: .current, now: context.date))
        }
    }
}

private struct ChallengesOfTheDay: View {
    let categories: [AdhkarCategory]
    let today: LocalDay
    @Environment(AppModel.self) private var model
    @State private var openTasbih = false
    @State private var wholeDua = false

    var body: some View {
        let kinds = DailyChallengePicker.kinds(on: today)
        let done = model.challengesDone(on: today)
        let count = kinds.filter(done.contains).count
        let history = model.challengeHistory
        let best = ChallengeStreak.best(history)
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("feature_adhkar_challenges")).font(.title3.weight(.semibold))
                    Text(count == kinds.count ? L("feature_adhkar_challenges_all_done") : L("feature_adhkar_challenges_progress", "\(count)", "\(kinds.count)"))
                        .font(.footnote)
                        .foregroundStyle(count == kinds.count ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                }
                Spacer()
                streak(ChallengeStreak.current(history, today: today))
            }
            ProgressView(value: Double(count), total: Double(kinds.count))
            ForEach(kinds, id: \.self) { kind in row(kind, done: done.contains(kind)) }
            Text([L("feature_adhkar_challenge_streak_note"), best > 0 ? L("feature_adhkar_challenge_best", "\(best)") : nil]
                .compactMap { $0 }.joined(separator: " · "))
                .font(.caption).foregroundStyle(.secondary)
        }
        .padding(18)
        .background(.background.secondary, in: .rect(cornerRadius: 26))
        .animation(.snappy, value: done)
        .sensoryFeedback(.success, trigger: count) { $1 > $0 }
        .navigationDestination(isPresented: $openTasbih) { TasbihView() }
        .task {
            await model.loadQuran()
            await model.loadHadith()
        }
    }

    /// The streak so far, lit once there is one.
    private func streak(_ days: Int) -> some View {
        Label(Formats.localDigits("\(days)"), systemImage: "rosette")
            .font(.subheadline.weight(.semibold).monospacedDigit())
            .foregroundStyle(days > 0 ? AnyShapeStyle(.white) : AnyShapeStyle(.secondary))
            .padding(.horizontal, 12).padding(.vertical, 7)
            .background(days > 0 ? AnyShapeStyle(.tint) : AnyShapeStyle(.quaternary), in: .capsule)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(LP("feature_adhkar_challenge_streak", days))
    }

    private func row(_ kind: ChallengeKind, done: Bool) -> some View {
        let label = L("feature_adhkar_challenge_\(kind.rawValue)_label")
        return HStack(alignment: .top, spacing: 12) {
            Button { model.setChallenge(kind, done: !done, day: today) } label: {
                Image(systemName: done ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 27))
                    .foregroundStyle(done ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary))
                    .contentTransition(.symbolEffect(.replace))
                    .frame(minWidth: 44, minHeight: 44, alignment: .topLeading)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .padding(.trailing, -10)
            .accessibilityLabel(label)
            .accessibilityValue(L(done ? "feature_adhkar_challenge_done" : "feature_adhkar_challenge_not_done"))
            .accessibilityIdentifier("challenge-\(kind.rawValue)")
            VStack(alignment: .leading, spacing: 3) {
                Text(label).font(.caption.weight(.semibold)).foregroundStyle(.tint)
                challenge(kind)
            }
            .opacity(done ? 0.6 : 1)
            .frame(maxWidth: .infinity, alignment: .leading)
            action(kind, done: done)
                .buttonStyle(.glass)
                .font(.subheadline)
        }
    }

    // MARK: What to do

    @ViewBuilder
    private func challenge(_ kind: ChallengeKind) -> some View {
        switch kind {
        case .dua:
            if let (category, dhikr) = DailyChallengePicker.dua(on: today, from: categories) { dua(dhikr, from: category) }
        case .quran:
            let reading = DailyChallengePicker.quran(on: today)
            title(name(of: reading))
            if case .surah(let number) = reading, !isArabicUI, let surah = model.quran?.surah(number) { detail(surah.translation) }
        case .tasbih:
            if let goal = DailyChallengePicker.tasbih(on: today) {
                Text(goal.dhikr.arabic).font(.custom("Amiri-Bold", size: 22))
                detail(LP("feature_adhkar_challenge_times", goal.count))
            }
        case .adhkar:
            if let category = adhkarSet {
                title(L("feature_adhkar_challenge_finish_adhkar", category.title.text(arabic: isArabicUI)))
                detail(L("feature_adhkar_challenge_progress_of", "\(model.adhkarDone(in: category))", "\(category.items.count)"))
            }
        case .prayers:
            title(L("feature_adhkar_challenge_prayers"))
            detail(L("feature_adhkar_challenge_progress_of", "\(model.settings.prayed[today.key]?.count ?? 0)", "5"))
        case .hadith:
            title(L("feature_adhkar_challenge_hadith"))
            if let hadith { detail(hadith.title.text(arabic: isArabicUI)) }
        case .sunnah:
            title(L("feature_adhkar_sunnah_\(DailyChallengePicker.sunnah(on: today).rawValue)"))
        }
    }

    private func title(_ text: String) -> some View { Text(text).font(.subheadline.weight(.semibold)) }

    private func detail(_ text: String) -> some View { Text(text).font(.footnote).foregroundStyle(.secondary).lineLimit(2) }

    /// The dua in Arabic (a few lines; all of it, with its meaning, on tap), where it comes from and how often.
    private func dua(_ dhikr: Dhikr, from category: AdhkarCategory) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            title([L("feature_adhkar_challenge_say_dua"), dhikr.count > 1 ? LP("feature_adhkar_challenge_times", dhikr.count) : nil]
                .compactMap { $0 }.joined(separator: " · "))
            Text([dhikr.preface, dhikr.text].compactMap { $0 }.joined(separator: " "))
                .font(.custom("Amiri-Regular", size: 21))
                .lineSpacing(8)
                .lineLimit(wholeDua ? nil : 3)
                .arabicBlock()
            if wholeDua, !isArabicUI { Text(dhikr.translation).font(.subheadline).foregroundStyle(.secondary) }
            Button(L(wholeDua ? "feature_adhkar_challenge_show_less" : "feature_adhkar_challenge_show_all")) {
                withAnimation(.smooth) { wholeDua.toggle() }
            }
            .font(.footnote.weight(.semibold))
            Text([L("feature_adhkar_challenge_from", category.title.text(arabic: isArabicUI)), Formats.localDigits(dhikr.reference.text(arabic: isArabicUI))]
                .filter { !$0.isEmpty }.joined(separator: " · "))
                .font(.caption2).foregroundStyle(.secondary)
        }
    }

    private func name(of reading: QuranReading) -> String {
        switch reading {
        case .surah(let number):
            return L("feature_adhkar_challenge_read_surah", model.quran?.surah(number)?.title ?? "\(number)")
        case .ayatAlKursi: return L("feature_adhkar_challenge_read_kursi")
        case .endOfAlBaqarah: return L("feature_adhkar_challenge_read_baqarah_end")
        case .firstTenOfAlKahf: return L("feature_adhkar_challenge_read_kahf_ten")
        case .threeQuls: return L("feature_adhkar_challenge_read_quls")
        case .pages(let count): return LP("feature_adhkar_challenge_read_pages", count)
        }
    }

    // MARK: Going to do it

    @ViewBuilder
    private func action(_ kind: ChallengeKind, done: Bool) -> some View {
        let open = L("feature_adhkar_challenge_open")
        switch kind {
        case .dua, .sunnah:
            EmptyView()
        case .quran:
            NavigationLink(open) {
                QuranReaderView(start: DailyChallengePicker.quran(on: today).start ?? model.settings.lastRead ?? QuranPosition(surah: 1, ayah: 1))
            }
        case .tasbih:
            if !done, let goal = DailyChallengePicker.tasbih(on: today) {
                Button(L("feature_adhkar_challenge_start")) {
                    model.start(goal)
                    openTasbih = true
                }
            }
        case .adhkar:
            if let adhkarSet { NavigationLink(open) { AdhkarReaderView(category: adhkarSet) } }
        case .prayers:
            NavigationLink(open) { TrackerView() }
        case .hadith:
            if let hadith { NavigationLink(open) { NawawiDetailView(hadith: hadith) } }
        }
    }

    private var adhkarSet: AdhkarCategory? {
        DailyChallengePicker.adhkar(on: today).flatMap { id in categories.first { $0.id == id } }
    }

    private var hadith: NawawiHadith? {
        guard let library = model.hadith else { return nil }
        return DailyContent.pick(library.nawawi, year: today.year, month: today.month, day: today.day, salt: DailyContent.hadithSalt)
    }
}

extension View {
    /// Arabic text on its own lines: starts at the right edge, whatever the app's language.
    func arabicBlock() -> some View {
        multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .environment(\.layoutDirection, .rightToLeft)
    }
}
