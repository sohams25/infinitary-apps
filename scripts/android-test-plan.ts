import { readFileSync } from "node:fs";

/**
 * The Android check's emulator journeys (docs/testing.md, "The Android check on request"): each part is one
 * instrumented test class under `android/app/src/androidTest/`, run alone on an emulator. A part that checks what
 * an iPhone part checks names it in `iphone`, and the parity ledger's row for that part then names the Android test
 * (docs/android.md, "The parity ledger"; tests/android-parity.test.ts). `owns` lists the path prefixes only that
 * part reads, so a change to them reaches it alone; any other change to the app reaches every part.
 */
export type AndroidPartRow = {
  name: string;
  /** The instrumented test class, by its full name. */
  test: string;
  iphone?: string;
  owns?: readonly string[];
};

export const ANDROID_PARTS = [
  // The words a count is told in on Android's own ICU, and Arabic's direction: an Android-only device check.
  { name: "words", test: "com.getinfinitary.app.journeys.WordsOnDeviceJourney", owns: ["android/app/src/main/res/values"] },
  // The scene's graphics-chip pen against its Canvas reference: an Android-only device check, as the emulator's
  // OpenGL ES driver is the boundary it proves.
  { name: "scene-pen", test: "com.getinfinitary.app.scene.ScenePenAgreementTest", owns: ["android/app/src/main/kotlin/com/getinfinitary/app/scene/"] },
  // The scene's renderer keeps drawing on its own thread through a stalled main thread: the device's Choreographer and
  // EGL are what it proves.
  { name: "scene-thread", test: "com.getinfinitary.app.scene.SceneRendererThreadTest", owns: ["android/app/src/main/kotlin/com/getinfinitary/app/scene/"] },
  // The first screen's sample (docs/android.md, "The sample"): its made-up cards, tasks and Activity, and both ways out.
  { name: "sample", test: "com.getinfinitary.app.journeys.SampleJourney", iphone: "sample" },
  // Several computers, join by its address, card notifications, Google in Settings through the test home's stand-in
  // Google, and the computer's own Settings pages against a test home started with Settings data (docs/android.md): each
  // joins a test home and skips itself without one, so until the emulator jobs start one they run locally
  // (docs/android-build.md, "Journeys that join a test home").
  { name: "homes", test: "com.getinfinitary.app.journeys.HomesJourney", iphone: "homes" },
  { name: "address", test: "com.getinfinitary.app.journeys.AddressJourney", iphone: "address" },
  { name: "push", test: "com.getinfinitary.app.journeys.PushJourney", iphone: "push" },
  { name: "google", test: "com.getinfinitary.app.journeys.GoogleJourney", iphone: "google" },
  { name: "settings-pages", test: "com.getinfinitary.app.journeys.SettingsPagesJourney", iphone: "settings-pages" },
  // Home's card row (docs/android.md, "Home"): the edges beside the shown card stand at its height after every way the
  // row moves, and "N new" shows each new card once. Both run in the sample, as the check has no computer to join.
  { name: "cards-edges", test: "com.getinfinitary.app.journeys.CardRowEdgesJourney", iphone: "cards-edges" },
  { name: "cards-new", test: "com.getinfinitary.app.journeys.CardsNewJourney", iphone: "cards-new" },
  // A card's answers stepper and default count, and a merge card's head and foot, on cards a test home raised
  // (docs/android-build.md, "Test homes").
  { name: "card-questions", test: "com.getinfinitary.app.journeys.CardQuestionsJourney", iphone: "card-questions" },
  { name: "cards-merge", test: "com.getinfinitary.app.journeys.CardsMergeJourney", iphone: "cards-merge" },
  // A card's form, media and proof log, live reads, run rows and diagram cover, on cards a test home raised.
  { name: "cards-form", test: "com.getinfinitary.app.journeys.CardsFormJourney", iphone: "cards-form" },
  { name: "cards-media", test: "com.getinfinitary.app.journeys.CardsMediaJourney", iphone: "cards-media" },
  { name: "cards-reads", test: "com.getinfinitary.app.journeys.CardsReadsJourney", iphone: "cards-reads" },
  { name: "cards-run", test: "com.getinfinitary.app.journeys.CardsRunJourney", iphone: "cards-run" },
  { name: "cards-diagram", test: "com.getinfinitary.app.journeys.CardsDiagramJourney", iphone: "cards-diagram" },
  // A card's thread on its back keeps the captain's place (docs/android.md, "Home").
  { name: "cards-place", test: "com.getinfinitary.app.journeys.CardsPlaceJourney", iphone: "cards-place" },
  // Notes on a card's body, by Point at and by a selection's Annotate, queued and sent with a reply (docs/android.md, "Home").
  { name: "cards-notes", test: "com.getinfinitary.app.journeys.CardsNotesJourney", iphone: "cards-notes" },
  // A card's picks, words and notes kept with the computer and shared with its other screens (docs/android.md, "Home").
  { name: "cards-drafts", test: "com.getinfinitary.app.journeys.CardsDraftsJourney", iphone: "cards-drafts" },
  // A choice carries the field's photos and notes, or waits on a computer that cannot take them (docs/android.md, "Home").
  { name: "cards-carried", test: "com.getinfinitary.app.journeys.CardsCarriedJourney", iphone: "cards-carried" },
  // A card under the keyboard (docs/android.md, "Typing in a card"). Each joins a disposable test home named by the
  // `joinLink` and `control` instrumentation arguments and skips itself without them (docs/android-build.md, "Test homes").
  { name: "keyboard-pinned", test: "com.getinfinitary.app.journeys.KeyboardPinnedJourney", iphone: "keyboard-pinned" },
  { name: "keyboard-scrolling", test: "com.getinfinitary.app.journeys.KeyboardScrollingJourney", iphone: "keyboard-scrolling" },
  { name: "keyboard-ways-out", test: "com.getinfinitary.app.journeys.KeyboardWaysOutJourney", iphone: "keyboard-ways-out" },
  { name: "body-field", test: "com.getinfinitary.app.journeys.BodyFieldJourney", iphone: "body-field" },
  // Swipe to decide (docs/android.md, "Swipe to decide"): the switch, the deck, throws, the popover menu, the 4-second Undo
  // hold and Critique, against the test home's swipe fixtures, so it runs locally like the other journeys that join a test home.
  { name: "cards-swipe", test: "com.getinfinitary.app.journeys.CardsSwipeJourney", iphone: "cards-swipe" },
] as const satisfies readonly AndroidPartRow[];

export type AndroidPart = (typeof ANDROID_PARTS)[number]["name"];

/** Where a part's test class lives. */
export const journeyFile = (row: Pick<AndroidPartRow, "test">) =>
  `android/app/src/androidTest/kotlin/${row.test.replaceAll(".", "/")}.kt`;

/** The phone generators, each of which writes Android files (docs/android-build.md, "Generated files"). */
export const PHONE_GENERATORS = [
  "scripts/generate-phone-contract.ts",
  "scripts/generate-phone-theme.ts",
  "scripts/generate-phone-scene.ts",
  "scripts/generate-phone-conversation.ts",
  "scripts/generate-phone-cards.ts",
  "scripts/generate-phone-settings.ts",
  "scripts/generate-messages.ts",
  "scripts/phone-android.ts",
] as const;

/** The Android check's own files: a change to one checks the check. */
export const ANDROID_LANE_FILES = [
  ".github/workflows/android.yml",
  "scripts/android-test-plan.ts",
  "scripts/affected-android.ts",
  "scripts/android-part-times.json",
] as const;

/** A path whose change the Android check reads: the app, a phone generator, or the check itself. */
export function androidPath(path: string): boolean {
  return (
    path.startsWith("android/") ||
    (PHONE_GENERATORS as readonly string[]).includes(path) ||
    (ANDROID_LANE_FILES as readonly string[]).includes(path)
  );
}

/** A JVM test's file, which the check's JVM tests and pictures run and no emulator journey reads. */
const jvmTest = (path: string) => /^android\/[^/]+\/src\/test\//.test(path);

export type JourneyReach = { parts: string[]; why: string[] };

/**
 * The journey parts a change reaches, in `parts` order: a part's own test file reaches that part, a path a part owns
 * reaches the parts that own it, a JVM test reaches none, and any other path `androidPath` reads, such as the app's
 * code, a shared journey helper, the build or a generator, reaches every part. An unreadable change reaches every part.
 */
export function journeyReach(
  paths: readonly string[] | undefined,
  parts: readonly AndroidPartRow[] = ANDROID_PARTS,
): JourneyReach {
  const every = (why: string): JourneyReach => ({ parts: parts.map((part) => part.name), why: [why] });
  if (paths === undefined) return every("The change could not be read, so every part runs.");
  const reached = new Set<string>();
  const why: string[] = [];
  for (const path of paths) {
    if (!androidPath(path) || jvmTest(path)) continue;
    const own = parts.find((part) => journeyFile(part) === path);
    if (own) {
      reached.add(own.name);
      why.push(`${path} is the ${own.name} part's test.`);
      continue;
    }
    const owners = parts.filter((part) => part.owns?.some((prefix) => path.startsWith(prefix)));
    if (owners.length > 0) {
      for (const owner of owners) reached.add(owner.name);
      why.push(`${path} is read by ${owners.map((owner) => owner.name).join(", ")}.`);
      continue;
    }
    return every(`${path} reaches every part.`);
  }
  return { parts: parts.filter((part) => reached.has(part.name)).map((part) => part.name), why };
}

/** A dealt job's recorded budget: about 20 minutes of journeys beside its emulator's start. */
export const ANDROID_JOB_BUDGET_MS = 20 * 60_000;

/** A part with no recorded time yet counts as this long until a run records one. */
export const UNRECORDED_PART_MS = 5 * 60_000;

/** Each part's recorded milliseconds on the emulator, from the Android check's own runs. */
export type AndroidPartTimes = Record<string, number>;

export function readAndroidPartTimes(path = new URL("./android-part-times.json", import.meta.url)): AndroidPartTimes {
  return JSON.parse(readFileSync(path, "utf8")) as AndroidPartTimes;
}

export type AndroidDealtJob = { number: number; parts: string[] };

/**
 * Deals parts into as few jobs of at most `budget` recorded milliseconds as the longest-first dealing fits: each part,
 * longest first, goes to the job it leaves lightest. A part longer than the budget runs alone. Each job keeps its parts
 * in the order given, and every part is dealt exactly once.
 */
export function dealAndroidParts(
  parts: readonly string[],
  times: AndroidPartTimes,
  budget = ANDROID_JOB_BUDGET_MS,
): AndroidDealtJob[] {
  if (parts.length === 0) return [];
  const ms = parts.map((part) => (times[part] ?? 0) > 0 ? times[part]! : UNRECORDED_PART_MS);
  const order = parts.map((_, index) => index).sort((a, b) => ms[b]! - ms[a]! || a - b);
  const deal = (count: number) => {
    const jobs = Array.from({ length: count }, () => ({ load: 0, indices: [] as number[] }));
    for (const index of order) {
      const lightest = jobs.reduce((best, job) => (job.load < best.load ? job : best));
      lightest.load += ms[index]!;
      lightest.indices.push(index);
    }
    return jobs;
  };
  const total = ms.reduce((sum, each) => sum + each, 0);
  let count = Math.max(1, Math.ceil(total / budget));
  let jobs = deal(count);
  while (jobs.some((job) => job.load > budget && job.indices.length > 1) && count < parts.length) jobs = deal(++count);
  return jobs
    .filter((job) => job.indices.length > 0)
    .map((job) => job.indices.toSorted((a, b) => a - b))
    .sort((a, b) => a[0]! - b[0]!)
    .map((indices, at) => ({ number: at + 1, parts: indices.map((index) => parts[index]!) }));
}
