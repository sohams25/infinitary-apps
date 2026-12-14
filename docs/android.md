# Infinitary on Android

The Android app is the second phone app beside the iPhone and iPad app (`docs/ios.md`), built from INF-10335's approved plan.
Like the iPhone app, it is a view of a computer, not a separate first mate or a place that runs work: it reads a computer through the published connection contract (`docs/contract.md`, `docs/connection.md`).
Its code lives in `android/`, which Phase 0 adds, and it reaches parity with the iPhone app in four phases, each ending at a gate the crew checks before the next phase starts.
The parity ledger at the end of this page names, for every part of the iPhone's check, its Android journey or the phase that builds it.

Each piece of this work is either an app change, which every Infinitary user meets, or a repo rule, which changes only how this project is built, checked and released.
The Android app, the desktop's knowledge of an Android phone and the phone generators' Android outputs are app changes.
The written rules, the Android lane in CI and the Play release workflow are repo rules.

## The rules both phone apps keep

The captain's phone principles hold on both phone apps (`docs/principles.md`):

- The phone apps add no feature the desktop app lacks unless the captain approves it first; the approved exceptions below hold on both.
- The center crew animation changes on the desktop app, the iOS app and the Android app in the same change.
- VoiceOver, TalkBack and other accessibility work waits until the captain asks for it.
- From the Phase 3 gate, every phone change edits both phone apps in the same change ("The two phone apps stay equal").

### Approved exceptions

Each feature the captain approved for the iPhone beyond the desktop has an Android form, built in Phase 3, except the sample, which Phase 1 builds so Play's reviewers can see the app without a computer:

| iPhone | Android |
| --- | --- |
| The Home Screen widget (`docs/ios.md`, "The Home Screen widget") | A home screen widget in Jetpack Glance that shows the same record: waiting and working totals, up to four waiting cards and up to three working tasks, with the same `infinitary://open/...` links. |
| Shortcuts: Message your first mate, Check what's waiting and Open a waiting card (`docs/ios.md`, "Shortcuts") | The same three actions as app shortcuts, with the same send limits and the same answers when the computer is out of reach. |
| The sample (`docs/ios.md`, "The sample") | The same sample cards and tasks on the first screen, before the phone joins a computer. |

## Phases

| Phase | What it builds | Where people get it | Gate |
| --- | --- | --- | --- |
| 0 · Foundations | The desktop recognises an Android phone; the phone generators write the Android app's files; the Android lane in CI; these rules; an answer on issue #201 | Nowhere yet | A bare app builds, runs its logic tests and takes its pictures in CI |
| 1 · MVP | Joining by camera code, pasted link, `infinitary://join` and nearby computers; Home cards with answers, replies, threads and drafts; Tasks, Activity, Stop, Steer and Continue, and the project filter; the message box with photos; the crew scene; 11 languages, themes, color themes and text size; Settings basics; compact and wide layouts and a hardware keyboard; the sample | Google Play's internal track, then a closed test | Every ledger part Phase 1 owns has a passing emulator journey, the emulator tiers hold their scene levels, Play's pre-launch report shows no crash or ANR, and an install from the internal track joins a computer |
| 2 · Away from the computer | Card alerts, through the app's own connection in a foreground service in place of Firebase Cloud Messaging ("Card notifications"); several computers; joining by address over SSH; Tailscale inside the app; panels, files on cards, take over and secrets approvals; Google in Settings; updating the computer | The closed test | Alerts arrive on an emulator while the app is in the background, and nothing of a card passes through a service of ours |
| 3 · Parity | The widget and app shortcuts; every Settings page; tablets, foldables and stylus; the Play listing in 11 languages | Google Play production, on the captain's ask | Every part in `PHONE_PARTS` has an Android journey and the parity ledger is empty; "The two phone apps stay equal" takes effect |

Phase 2 and Phase 3 each start with a plan of their own, which the captain approves before its building starts.
The crew builds Phase 0 and Phase 1; outside contributors take later parts the crew lists as open for them (the captain's community answer on INF-10335).
Android 10 is the lowest version the app supports.

## Architecture

The app is native Kotlin with Jetpack Compose screens and Material 3 components (the captain's toolkit answer on INF-10335).

- **The kit.**
  The iPhone's `InfinitaryKit` is ported to plain Kotlin: the session (hello, replay and catch-up, frame parts, pings, silence watch, dial rounds and reach states), pinned TLS 1.3 with a client certificate, the push seal and the task rules.
  The phone's private key stays in Android Keystore, in StrongBox where the phone has it.
  The kit's tests replay the same fixtures the iPhone kit reads, so both phones read the computer alike.
- **Generated parts.**
  Each phone generator (`generate-phone-contract.ts`, `generate-phone-theme.ts`, `generate-phone-scene.ts`, `generate-phone-conversation.ts`, `generate-phone-cards.ts`, `generate-phone-settings.ts` and the phone's message files from `generate-messages.ts`) writes an Android output beside its iPhone one, and `pnpm check` holds both fresh.
  Words go to `strings.xml` with plurals in every catalog language, Arabic right to left.
- **Cards and panels.**
  Card and panel bodies run the generated card runtime in a sandboxed Android System WebView, with a page for the card shown and its neighbours, capped by the phone's memory class.
- **The crew scene** is described below.
- **The device system.**
  The desktop knows an Android phone as its own device system in the connection contract, through a named contract change that keeps older views reading a phone (`docs/contract.md`).

### Joining

A phone joins a computer four ways, each ending in the same join link: scanning the code under A phone in the computer's Devices with the camera (CameraX frames read by ZXing), pasting that link, opening an `infinitary://join` link, or picking a computer that announces `_infinitary._tcp` on the network (Android's network service discovery), which then asks for its link.
The join keeps the iPhone's order: a pinned `GET /connection` that must answer 426, then one `POST /pair` that is never retried, so a pairing the computer may already have taken is never sent twice.
Every request rides TLS 1.3 through OkHttp with the app's own trust manager, which accepts only the computer key pinned in the link, and its own key manager, which presents the phone's certificate.
The phone's P-256 key is made once in Android Keystore, in StrongBox where the phone has it and its trusted environment otherwise, and the phone names its system `android` when it joins.
The computers it joined are saved in the app's no-backup folder, so a backup or a move to a new phone never carries one along ("Several computers").

### Several computers

The phone keeps every computer it joined and shows one at a time, as the iPhone does (`docs/ios.md`, "Several computers"); the app's own list, `kept.json` in the no-backup folder, holds the computer shown first and the others after it, and a phone that kept one computer before reads its `joined.json` as that computer, shown, until the first save.
The list is saved whole, by writing a new file and renaming it over the old one, so a switch or a forget cut short leaves the list as it was.
A list that cannot be saved is not changed, and the screen says so; a list that cannot be read counts as no computer, and the first screen says so (`PhoneKeptMacsFiles`).
Home's computer panel lists the other computers, each with a mark: Answers now, Not answering from here or Looking.
`lookAtComputers` asks each address of each computer with the pinned `GET /connection` and marks a computer answering as soon as any of its addresses does; the panel looks again when it opens and when the phone's network changes, and a look switches nothing.
A tap on a computer shows it, and the phone never switches by itself, whatever a computer's reach.
**Add another computer** shows the first screen's four ways in, and the one for an address, over the computer shown, which stays kept and connected; a join, Cancel or Back returns.
Leave and Forget act on the computer their confirmation named: forgetting the computer shown shows the one shown most recently next, and forgetting the last shows the first screen.
A computer that takes this phone off its list on its own is forgotten alone, and the computer shown next says so, or the removed screen shows when it was the last.
Each computer has a session of its own, and `PhoneHome` keeps one for every kept computer while the notification service runs ("Card notifications"), otherwise one for the computer shown.

### Joining by its address

The first screen's fifth way in joins a computer with Remote Login or an SSH server on, by its address and an account, with no code to scan, as the iPhone's does (`docs/ios.md`, "Joining by its address").
The sheet lists the computers announcing `_ssh._tcp` on the network and a **Look on this network** that, once the person confirms, tries port 22 of the other addresses of the phone's own private network and lists those that answer with an SSH banner (`PhoneSshNearby`).
The sign-in, the sheet and the notification service below are ported from the community Android app by Leonardo Diego (upstream pull request #421).
The phone signs in with its own P-256 key, made once in Android Keystore apart from the key of its pinned connection, which signs through sshlib's `SignatureProxy` so the private key never leaves the Keystore.
The computer's SSH key is asked first and sent nothing until the person says yes: the first sign-in stops at an unknown key and shows its `SHA256:` fingerprint with **Trust** and **Not this one**; a yes is kept by `host:port` in `trusted-homes.json` in the no-backup folder, and a later key that differs from the one trusted stops the join with no way to trust over it (`PhoneHostCheck`).
A computer that refuses the phone's key asks for the account's password once; the password only places the phone's key in the account's `authorized_keys`, then the phone signs in with the key, and it is kept nowhere.
A computer that takes no password shows the key line to copy and a **Try again**.
Once in, the phone asks the computer for a join link with `curl` and joins with it at once, trying the typed address first; the link is never shown, and a computer too old to answer one, with no `curl`, or one the phone is too old for says so in its own words.

### Card notifications

A computer's Notifications switch decides whether a card that arrives raises a notice (`docs/ios.md`, "Notifications"); the phone reads it when the card arrives.
`PhoneCardWatch` learns the cards of the first read and a reload without announcing them, then names each card that arrives later, each reply the computer answers, and each card that leaves the stage; a card put aside or already read on the phone is not news.
`PhoneSession.news` gives that to the app: `CardNotices` raises one notification for each, in the words the computer's own notification shows, withdraws it when its card leaves, and a tap opens that card on its computer, showing the computer first when another is shown.
With more than one computer kept, a notification names its computer; none is raised for the computer shown while the app is on screen, where Home and the in-app notice show its cards.
The in-app notice (`PhoneSession.notice`) still names the newest card for as long as the app is on screen.

The plan above sent card alerts through Firebase Cloud Messaging, sealed end to end through the relay (`docs/phone-push.md`).
The app keeps a connection instead: `NoticeService`, a foreground service of type special use, holds each kept computer's session while the app is in the background, and `RestartReceiver` starts it again after the phone restarts or the app updates.
This departs from the plan on purpose: no service of ours and no Google service sees a card, the app needs no Google account or Play services to be told, and it works the same on a phone without them.
It costs a standing notification, which Android requires of a foreground service and the app keeps at the lowest importance, and a connection Android's battery saving can delay or end, so an alert on a phone that restricts the app in the background may come late, and a maker that blocks starting at boot leaves the service stopped until the app is opened.
On Android 13 and later the app asks once for the permission to show notifications, the first time it keeps a computer; with a no, or with the app's cards channel turned off, the service does not run, only the computer shown stays connected while the app is on screen, and the in-app notice still names a new card.
The service stops itself once no computer is kept.
Settings' Devices page says whether notifications are on for this phone, as the iPhone's does, and a button opens Android's own notification settings for the app once they are off.

### The sample

The first screen says the app works with Infinitary on a computer, links the downloads page, and offers **Look around a sample**, which opens a made-up computer, as on the iPhone (`docs/ios.md`, "The sample").
`PhoneSampleHome` in the kit answers the same connection a joined computer answers, in this process, through a `PhoneSocket` that stands in for the pinned WebSocket; the app's own views draw its cards, tasks and Activity.
Its words are the catalog's `phoneSample*` messages in the phone's language, its data is the iPhone's three cards and four tasks, and it dials nothing and keeps nothing: no key in Android Keystore, no saved computer and no notification ask.
Answering a card takes it off the stack and moves its task to Done; a reply under a card joins its thread; a message to the first mate gets one fixed reply saying it stayed on the phone; a started task's Crewmate tab reads an empty session; any other ask is refused with a line saying the sample cannot do it.
A line under the bar says it is a sample with **Leave the sample**, Settings' Your computer row reads Sample computer · Sample, and Your computer shows only the sample with the same control, which has focus as the page opens from a keyboard, while Enter or Space on the sheet itself leaves after a tap has put the phone in touch mode; leaving, or joining a computer, returns to the first screen, and opening it again starts over.
The first screen itself holds focus as it opens, so a hardware keyboard's first Tab rings the downloads link, then the three ways in and the sample row.
Play's reviewers open the sample from the first screen, since the app needs no sign-in.
The `sample` part (`SampleJourney`) drives it from the first screen, by keys, through a message, a card, Tasks, a refused move, a task's Crewmate tab, Activity, Settings and both ways out; it reads the downloads link's address without visiting the site.

### Home

Home is the row of cards: one card shown with its neighbours' edges beside it and a pager under it.
Each card's body runs the generated card runtime in its own Android System WebView page, served from the app's assets with no network; the card shown keeps its page, and its neighbours keep theirs only on a phone whose memory class is 192 MB or more.
The row is a ring (`CardRow`, `CardRowModel`; the iPhone's `PhoneCards`): past the last card comes the first and before the first the last, and with two cards the other sits on the side the last move came from.
While the row is still, a card beside the shown one is its plain edge, as tall as the shown card, so a screen reader or a search finds one card; a swipe's start builds the cards beside it as real panes, and once the row rests they are plain edges again.
A sideways swipe anywhere on the shown card, outside its body's own controls, moves the row with the finger.
The first 10 dp decide: travel at least 1.5 times as far sideways as up or down swipes, and anything else is the card's scroller's; a finger that rests half a second before it moves selects text, and two fingers never swipe.
`PhoneSwipeRecognizer` decides it from the touch's own samples (`PhoneTouchTrail`), so a swipe the app hears late, all at once after a busy moment, still moves the row as far as the finger went, and `Modifier.phoneSwipe` puts the recognizer on a view.
Every card leans about its own foot: the one the finger took up to 3 degrees at the slide-on point and every other card two thirds as far.
Letting go past 35 percent of the card's width, or faster than 500 dp a second, slides to the next card, and anything less glides back.
The count changes the moment the finger lifts and the row glides the rest of the way on a spring with no bounce that starts at the finger's speed and settles over the page time (`PhoneCardRowGlide`); a late frame slows the glide for that frame and never makes it jump.
A swipe past the first or last card goes round, and with one card the row moves 30 percent as far as the finger and glides back.
The swipe waits while the keyboard is up, and the chevrons still change cards.
A body tells the app where its own sideways controls sit, so a swipe starting on one stays the body's: a script injected into every frame of the card's page reports the rectangles of sliders, canvases, draggable elements, elements whose `touch-action` keeps sideways panning or whose cursor grabs, and sideways scrollers (`CardBody.claimedAt`).
A System WebView that cannot inject the script reports none.
The pager's chevrons go round past either end and are never greyed out while two or more cards are on Home; a dot on a chevron says a new card lies that way, and the count's menu lists the cards' titles and shows the one picked with no slide.
"N new" shows each new card besides the shown one once, in the stack's order, and goes away once it has shown them all rather than going round again; before it goes it comes back once to each card it passed before that card's body drew (`PhoneNewCards`).
Under Remove animations (an animator duration scale of 0) the row stays still: the shown card dims and the chevron on the side the finger heads to brightens as the finger moves, and a page turn shows the new row without sliding.
When the shown card leaves the stack the card that comes up is the Mac's choice, the first unread card, else the one after it, else the one before (`PhoneCardDeparture`); a card marked `holdsPlace` comes forward unless a text box holds the keyboard.
A card's choices sit at its foot, the default last at the trailing edge, wrapping onto another line when they do not fit, and a label wider than the row wraps inside its button; a live note has only its one button, Done or Got it.
While a required question in the body has no answer, the default is drawn muted, a faint hairline with muted words, and a press on it says to answer each required question first.
A choice, a note's button, a reply and Put aside are shown at the tap, as on the iPhone: the card leaves the row before the computer answers, and a refusal brings it back with the computer's words in the change notice.
A change runs on the session's own scope, so a card that leaves at the tap still hears its outcome.
Critique on a ready plan card (#426) answers nothing, as on the Mac: its tap sends the choice with no intent (`PhoneSession.pressInPlace`), so the card stays on the row and the computer redraws it in place, and a refusal shows in the change notice.
A card's picks, reply words and queued notes are kept with the computer (`PhoneCardDrafts`), so every other screen shows them and a pick made out of reach goes once the computer is back; changes are off with the session's words while the computer is out of reach or lets the phone only read.
A card's thread is on its back, as on the iPhone (`docs/ios.md`, "Threads and replies"): the latest line under the face turns the card over with a half turn, a cut under Remove animations, and Card or Ctrl+\ turns it back; a line that lands while the face shows lights the latest line and a dot on Card, and never turns the card.
The back opens at its foot and follows new lines there; read above, it holds its place and counts new lines on a jump down (`PhoneThreadPlace`).
A reply shows at once with Sending until the computer has it, and links in a line open in the browser when they are web addresses.
The reply field takes photos from the picker or the camera and notes: Point at, then a press on a part of the body, or Annotate in a selection's menu, opens the note editor under that part, which queues the note with or without a comment; a sent note in the thread lights its part on the face again.
While photos or notes wait in the field the footer says what goes with whichever choice is pressed, in the Mac's words; a computer that cannot take them holds every choice and says why (`PhoneChoiceCarry`).
The shown card reads its thread and is marked seen once the computer is in reach, again each time it comes back.
A card's pictures, project fonts, recordings, sound clips and proof logs come through the pinned connection by their minted names alone, as the iPhone's `CardAssets` reads them (`PhoneCardAssets`); any other address a body asks for loads nothing.
A read waits until the computer is in reach and asks again after a reconnect, so a card drawn before its pictures could be read still shows them.
A recording or clip arrives in 1 MB pieces up to 16 MB, any other file up to 8 MB, and a body keeps up to 32 MB of what it read, in memory only.
A body's `inf.data(src)` reaches native code only for a data file the body names; native code checks the minted name again and reads the computer's copy as text, up to 8 MB, each time it is asked (`inf:cards:data`, `docs/card-authoring.md`, "Data by reference").
A tap on a picture or a diagram opens it full screen in a web view with no script and no message listener: fitted, a pinch up to eight times fitted, a double-tap to its own size centred where tapped and back, and Done, a swipe down while fitted, Back or Escape to close; a diagram carries the bundled faces it names inside it.
A part that opens live, such as the architecture map, opens instead in a full-screen cover titled Card diagram (`CardDiagramCover`, INF-3881): in the card one finger on the map scrolls the card, and a tap on it or on its Full screen asks for the cover with where the map stands.
The cover is a second host of the same body, with no choices, draft or sound, opened at that place with its frame filling the cover; a drag moves the map, a pinch zooms and a tap chooses a box, and Done, Back or Escape hands the last place back to the card's map, which goes there.
A recording plays in its sheet with Android's media player from memory, writing nothing to disk.
A sound clip plays in the strip under the body (Play, Pause or Replay, a seek slider and the time), pauses when the app leaves the screen, and stops when its card leaves the front or can no longer be answered.
A proof log opens in a sheet of its own, in the mono face and selectable, drawn in blocks of whole lines so a half-megabyte log scrolls.
A card's head is the Mac's: its kind (Decision, Note, Attention, Ended or Past), its task key, which opens the task, where it runs, its model, a revised line, and for a crewmate's card seven risk dots whose press opens a sheet naming each dimension, its level and the crewmate's why; the minus puts a live card aside, closes an ended card with the words in its field, and hides a past one.
A merge card's facts, split off its body by the page, stand over the choices in a second read-only body (`CardBody`'s strip), and what happens after the merge, the captain's own steps first, follows its body; a card that merges nothing leads with the steps only the captain can do.
The footer's count reads the body's picks (`1 to answer · 1 default`) between a previous and a next arrow once the body has questions (`PhoneCardWords.answersLine`): a press on the count goes to the next question with no answer and an arrow goes to the previous or next, round past either end, each bringing the question into the card's view; Ctrl+J and Ctrl+Shift+J step the same way from a hardware keyboard, and Ctrl+Shift+M puts the card in front aside.
A card ended after the captain had seen it stays as a note with one Close button; a past card (`inf:cards:past`, read for a card that departed and on `past_card_shown`) shows its last-seen body with inert choices, the chosen one at full contrast, and the words sent with it.
A body's `inf.subscribe` reads reach the computer only when it serves panels, only on the card read channels (`PhonePanelRequest.cardReads`), and a body hears a push on its channel while it shows and asks again when the computer comes back in reach (`PhoneSession.hearReads`).
The host looks at a shown, loaded card's body every two seconds and pings it; three silent looks in a row stall it (`PhoneCardWatchdog`), and the card drops the body for Retry while its native choices stay.
A card's files, open or past, show as rows with Open, folding at five into three rows and a counting row with Show all and Show fewer, and no Save all: Open reads the file from the computer a piece of 1 MB at a time (`inf:cards:file`), checks each piece and the whole against the card's sha256 (`PhoneCardFileFetch`), shows a progress bar and Cancel, then hands the copy to the system's viewer through a content provider limited to the app's cache folder; a mismatch, a refusal or Cancel removes what was written, a file over 1 GB is refused before any read, the copy goes when its rows go, and each start of the app removes the folder.
Home says Out of reach and Catching up as the iPhone does.
The app gives one soft haptic when the computer accepts a footer choice, a note's button, a reply, a message from the message box or a change from a task's record, or comes back after Out of reach, on whichever tab is shown; a choice made inside a card's body plays none, and neither does a refusal.
A trip away keeps the connection for 30 seconds after the app's last window stops (`PhoneSession.AWAY_KEEP_MS`), about the background time iOS gives the iPhone app (`docs/ios.md`, INF-1528), so a short trip comes back in reach on the same connection with what changed meanwhile already read, and a longer one closes it and catches up on the return.
The app counts its windows' starts and stops (`PhoneOnScreen`), since Android can start a window made again, such as a relaunch over the shown one, before the old one stops; only the last stop sends the connection away.

### Swipe to decide

With **Swipe to decide** on under Settings, Appearance (the iPhone's INF-9611 plan: off by default, kept on this phone alone in `PhoneSwipeToDecide`, never sent to the computer), Home draws the cards as a deck (`CardDeck`, `CardDeckModel`; the iPhone's `PhoneCards` deck) in place of the row.
Up to two peeking card edges show 8 dp apart above the shown card at 97% scale, and the chevrons, the count's menu and the paging keys change cards.
The deck has one order (`PhoneCardDeckOrder`): the cards drawn under the shown card are the ones after it in stack order, going round, less the card held for Undo and the cards whose choice went to be sent, and when the shown card leaves by a throw, a menu pick, a tapped button, putting it aside or closing on the computer, the card drawn under it comes up; an unread card elsewhere waits for "N new".
From the touch that starts a drag until the deck rests again, a finger, a throw in flight or the parked menu holds the deck: the cards underneath stay the ones drawn at the touch and a card asked for meanwhile waits and flies in once the deck rests.
A sideways throw on the shown card uses the same recognizer as the row (`phoneSwipe`) and leans the card up to 8 degrees about its foot, deciding past 40% of the card's width (160 dp at most) or after a flick of 800 dp a second with 10% travel.
A bookmark behind the card's face (`PhoneSwipeBookmark.slide` keeps its label on screen through the lean) shows the choice's label, outlined while dragging and filled at the decide line with one haptic tick; right-to-left layouts mirror the sides.
`PhoneSwipeDecision` resolves each side from typed facts only: toward the main button presses the `default` action or a note's one button; the other way puts a note aside, presses a lone non-danger other button, or opens a popover menu above the deck's foot (a lone card has no pager) when there are two or more other buttons or a lone `danger` one (danger rows first and set apart, the card's no last; rows wake 300 ms after let-go; an outside tap, Escape, a changed card or a lost computer closes it and glides the card back).
A throw alone never presses a `danger` choice, an `onMac` choice, a Secrets approval, save or bring, or a default with a required question unanswered: on the main side the card moves 30% as far as the finger, its reason shows in a dashed pill in the tab strip's place, and it glides back; on the other side the menu opens.
A thrown choice or menu pick waits 4 seconds in `PhoneSwipeHold` with an Undo capsule and Ctrl+Z in the count's place; the next throw, a button tap, opening the menu, leaving the app or turning the switch off sends it at once, and Undo, a changed or closed card, or losing reach drops it unsent and flies the card back from the side it left, saying why for 4 seconds.
Each throw and tapped fly-off carries a token (`PhoneSwipeFlights`): Undo, a chevron, the count's menu, turning the switch off and the shown card closing cancel it, and a flight that lands cancelled neither holds nor sends.
A throw on a card that cannot take a press right now says why in the reason pill (`PhoneSwipeWait`): still loading, sending, or out of reach.
A tap on a footer choice that happens on the computer says "Do this on" the computer's name and sends nothing, with the switch on or off, as the iPhone's `PhoneCardActions` does.
With the keyboard up a sideways drag leaves the card where it is, and a card under the shown one takes no touch and no focus.
Critique on a ready plan card answers nothing: no throw or menu offers it, and its tap sends it with no choice intent and no fly-off.
Under Remove animations the card stays still and darkens while a chip at the choice's side carries the label and the reason, with no bookmark.
`PhoneSwipeToDecideTest`, `PhoneCardDeckOrderTest` and `PhoneSwipeBookmarkTest` are the iPhone's three suites on the JVM, and the `cards-swipe` journey (`CardsSwipeJourney`) drives the switch, deck, throws, Undo, menus, required question, note, deck order, held deck and Critique against the test home's swipe fixtures.
A card's Secrets approval, save and bring buttons are read as typed facts (`PhoneSecretAsk`, `PhoneSecretBring`) so a throw never presses them.
The deck keeps the bodies of the shown card and, on a phone whose memory class is 192 MB or more, the card under it; the card held for Undo and the card before the shown one are built again when they come back.

### Typing in a card

A card keeps its text boxes in view under the keyboard by the iPhone's rules (`docs/ios.md`, "Cards"), which `CardKeyboardLayout` and `CardKeyboard` word in pixels.
The card's frame is the room the stage offers: a card taller than that room scrolls inside it, and the keyboard never reshapes it.
The top bar, the task's key and the minus, stays above the scroller, which holds the title, the body and the thread; on a phone on its side the bar scrolls with them, so a reply keeps the little room the keyboard leaves.
The reply field always stands whole at the card's foot, so a long body never pushes it out of the card: the captain found the reply clipped at the card's foot on an Android phone, while the iPhone scrolls it with the body.
The choices stand under it only while the bar and the foot take at most a quarter of that room (`CardKeyboard.PIN_SHARE`), and otherwise come after the body in the scroller; a hairline sits above the foot while the body runs on beneath it.
While a card's box holds the keyboard the frame keeps the shape it had, and a card whose bar and foot stand taller than the room the keyboard leaves rises inside it as far as shows its choices without the reply's top leaving the room.
While a card's reply or a text box in its body holds the keyboard, the pager, the last turn and the message box step aside, the message box staying composed with no room, so its draft and any send in flight carry on, and the card grows down to 8 dp above the keyboard; they come back as the keyboard closes.
While the message box holds the keyboard nothing steps aside, except that on a phone on its side the pager does.
A text box in the body is read from every frame of the card's page by a script the web view injects at document start (`CardBody.FOCUS_SCRIPT`), which reports its rectangle to native code; the card's scroller brings the box into view with 16 dp under it where the room holds the box and that margin.
A card that runs past its scroller runs 16 dp further while a box in its body types, so a box at the body's foot can rest with that margin.
A person starting to scroll the card, a pull down that starts anywhere on it and a tap on its head put the keyboard away, and the head's own buttons keep their taps; the scroller following the caret never does.
However the keyboard goes, Back included, the card's box lets the focus go with it, as the iPhone ends typing when its keyboard goes.
While the reply holds words under the software keyboard the choices draw quiet, and a tap on one only puts the keyboard away, so the next tap chooses; with a hardware keyboard and no software keyboard up they stay lit.
The reply's words are the card's draft, which lives with the session, so they survive Android recreating the window.
`CardKeyboardTest` holds the arithmetic, and the `keyboard-pinned`, `keyboard-scrolling`, `keyboard-ways-out` and `body-field` journeys hold the behavior against a test home (`docs/android-build.md`, "Test homes").


### Tasks, Activity and the record

The bar's strip is Material 3's connected button group: Home, Tasks and Activity, each an icon with its name read aloud.
On a compact window the strip switches the screen; on a wide one (`PhoneLayout.wide`) Home stays on the right and a sidebar on the left holds Tasks or Activity.
A tab, once opened, stays as it was left while another shows (`KeptTabs`): Tasks keeps its scroll, search and folds, Activity its place, and Home its card pages, which are never built again for a switch; the tab coming in fades in over `--dur-fade`.
A card on a hidden Home is not the front card: it is not marked seen and plays no sound; and an empty stage leaves while Home is hidden, so its crew play no emotes nobody sees and take up their pan and zoom afresh.
Tasks draws the kit's `PhoneTaskList` sections with their marks, words and wait lines, a search that also reads older closed work from the computer, and the tag row; Backlog and Done fold.
An urgent, high or low open or active task adds the Mac's priority mark between the status mark and the key (`TaskPriorityMark`, read by `PhoneTaskList.priority` as the Mac's `taskPriorityMarkOf` reads it), and its word ends the row's spoken label.
The board follows the computer's deltas (`PhoneBoard.applying`) and reads it whole again past a gap; closed rows are read only when Done is opened, a search runs or a closed task's key is pressed.
Pressing a row follows `PhoneBoard.opening`: a card waiting on the captain comes forward on Home, otherwise the task's record opens.
A row's Start sits on it as on the Mac (`PhoneRowMoves.rowStart`), and a long press, or the keyboard's context-menu key, offers the Mac's row moves (`PhoneRowMoves.longPress`), asking first where the Mac asks.
Start and Continue show at the tap and go back if the computer refuses them; every other move follows the board, and a refusal says why.
The record draws `PhoneRecord`'s bar, status, attention, facts and tabs: Info, Timeline, Cards, Activity and Crewmate.
Its top row is the Mac's status pill, then the pill's reason, the priority mark of an urgent, high or low open or active task named by its word, and the key.
Timeline draws the detail read's `time` (`PhoneTaskTime`) as the iPhone's does: one row per lane on one shared track with its total, and a press on a lane lists its stretches; a home that sends no `time` shows no Timeline tab.
Info folds the captain's words, why the task was filed and why it has no plan under the goal, shows its tags, and closes the crewmate, branch and policies in a More row.
Its bar offers Drop, Dismiss and the next step (Start, Try again, Continue, Start again, Show the card or Done), and the Crewmate tab shows the transcript, Stop and the Steer box with photos.
The record slides in over the list from the trailing edge over `--dur-med` on `--ease-out`, and out the same way, leaving the list where it was.
Predictive back draws the record following the gesture and closes it when the gesture commits; a Settings page and the camera screen follow the gesture the same way, and sheets follow it as Material 3 draws them.
The Files tab waits for files on cards in Phase 2.
Activity lists the computer's lines, newest at the bottom, follows new lines while the reader is at the bottom, and opens a line's summary or its task's record.
The project filter (`PhoneProjectFocus`) narrows Tasks, Activity and Home's cards to one project, lights that project's crew in the scene and dims the rest, is saved on the phone per computer, and says how many tasks wait elsewhere.
A card that arrives while the app is open raises the iPhone's new-card notice once the computer's Notifications switch reads on (`PhoneSession.notice`): a pill at the top of a compact window's Tasks and Activity, under the reach line and the focus row, with New card and the card's title.
On Tasks it sits under the search too, the open field with its tag row or the row holding the search button, so it never covers the words searched for or the way into the search.
Its tap, or Enter once Tab reaches it, opens the card on Home, letting a card the project filter holds back through until the focus changes, as a Tasks row's card does, and a swipe up or to the side dismisses it.
The first read after joining or a reload learns the cards without announcing them, a card put aside is not news, and the notice stays until its card is read on Home, the pill is tapped or swiped, or the connection stops; Home and a wide window show no pill.

### The message box and the Conversation

The message box floats over Home with the last two rounds above it, the older one dimmed and fading once its reply is complete.
It sends the words and up to the picture budget's photos from the system Photo Picker, as JPEG of at most 2,048 px with 12 MB a set (`PhonePictureBudget.SET_BYTES`) rather than the iPhone's 25 MB: a message goes as one frame, and OkHttp closes the socket rather than send more than 16 MiB (`PhoneSocket.MOST_BYTES`), so a longer message is refused before it is sent and stays in the box.
The app asks for Android's large heap, since encoding such a frame holds several copies of it at once; dictation is the keyboard's own.
A message is shown at the tap and comes back into the box when the computer refuses it.
The photo button is always drawn and only turned off while changes are, and the line under the box keeps its room and follows the patient reach as the iPhone's does, so a redial the computer answers within the patience never moves the box or says anything.
On a computer that lets the phone only read, the box sends plain words to a home that hears messages while reading, and stays closed otherwise.
Pressing the rounds opens the Conversation sheet: Everything reads the computer's pages of 30 rounds oldest first, with day and time marks, and Cards lists the cards waiting on the captain and those they answered.
A computer from before the Conversation answers no read, so the last turn stands in and the sheet says so.

### The Home Screen widget

The widget shows, at a glance, what Home shows: how many tasks wait on the captain and the newest of their cards, and how many crew work now and which (`docs/ios.md`, "The Home Screen widget").
It is built in Jetpack Glance and comes in a small, a medium and a large size, drawn in the phone's own look.
It draws a record the app writes; it holds no connection and changes nothing, so every tap opens the app.
The widget and the shortcuts below are ported from the community Android app by Leonardo Diego (upstream pull request #421).

The record (`PhoneGlance`, in the kit, version 1) holds only what Home already shows: the computer shown, by pin and name; when its facts were true; the waiting and working totals of `PhoneProjectFocus.pills`, every project on that computer whatever the phone's project focus, so they match the Filter's All projects; how many cards of Home's stage still wait, from which the widget counts "+N more", with minimized, answered and author-ended cards left out; up to four of those cards in Home's order, each with its id, task, key, title, what it asks and its project; up to three tasks of crew working now, the ones the working total counts (`PhoneProjectFocus.light`), the most recently written first; and the app's colors in each base.
Times are in milliseconds, as the computer's are.
`GlanceStore` keeps the record in `glance.json` in the app's no-backup folder, since it holds card titles; a record that cannot be read, or is of another version, draws as none.

`GlanceWriter`, which `PhoneApp` starts with the process, watches the screen: while a joined computer shows and its board is read (never the sample, which writes nothing), each change of what the record holds writes it and draws the widget again (`GlanceWidget().updateAll`), and the app leaving the screen writes it once more.
Each write is stamped with the last time the computer was heard, never later than the write, so facts kept while the computer is out of reach never read as true just now.
Leaving or forgetting the computer, showing none at launch and the computer removing the phone write a record that names no computer, and the widget then says to open Infinitary and join a computer.
On its own Android draws the widget again about every 30 minutes (`updatePeriodMillis`, the least it allows), and its time follows the app's rule: the time of day, with the month and day in front when it is not today (`PhoneFormats.since`).

Each tap opens an `infinitary://open` link that carries ids only (`PhoneGlanceLink`), which `MainActivity` reads beside `infinitary://join`: `card/<id>?computer=<pin>` opens that card on Home as a new-card notice's tap does, letting it through the project focus; `task/<id>?computer=<pin>` opens that working task's record in Tasks; `message` opens Home with the message box focused and the keyboard open; and `home` opens Home.
A card or task link of a computer other than the one shown opens Home instead.
The small widget is one tap target, its first waiting card or Home; the medium and large widgets link each row, and the large one carries the message box, which only opens Home ready to type.
With no card waiting, the widget shows the first mate in its settled pose, still, with an ember dot for each working task beside it, up to six.
Glance has no canvas, so the app draws that pose as a picture (`firstMate`), the iPhone's tesseract and its dots.

The widget differs from the iPhone's where Android does:

- The iPhone's second slot, written from the computer's pushes while the app is closed, has no Android form yet: the widget shows what the app last wrote, and says when its facts were true, until the app is open again.
- Glance draws the system's sans serif and monospace faces, not Space Grotesk and JetBrains Mono, and has no styled spans, so a card's key leads its title in one line.
- Card titles are never marked private; the widget is for the Home screen only (`widgetCategory`), so they are not drawn on a lock screen.
- Android's widget picker shows no sample card before the phone joins a computer.

`PhoneGlanceTest` covers the record's shape and version, its limits, what it holds of a recorded board and in what order, and the links; `GlanceWriterTest` covers what the app writes and when, `GlanceWidgetTest` what each size draws and where each tap leads, and `GlanceOpeningTest` where a link of another computer goes.

### Shortcuts

Android offers the three actions as launcher shortcuts, which the app's icon shows on a long press: Message your first mate, Check what's waiting and Open a waiting card (`shortcuts.xml`; `docs/ios.md`, "Shortcuts").
None answers a card, merges or changes work.
Each is `ShortcutActivity`, a small dialog over whatever the person was doing, so the app itself does not open, except for Open a waiting card, which opens Infinitary on the card.
The dialog counts as one of the app's windows (`PhoneOnScreen`), so the phone's own connection starts for it when the app is not in front and stays the short while a trip away keeps it.
The iPhone's Siri phrases, its Shortcuts parameters and its Face ID or passcode ask have no Android form: a launcher shortcut runs from the unlocked phone.

- Message your first mate takes one text and sends it over the phone's own pinned connection, waiting up to 15 seconds (`PhoneShortcut.SEND_LIMIT_MS`) for the computer to be in reach and to answer.
  It says Sent only after the computer accepted; when the computer stays out of reach, or the send fails before it leaves, it says nothing was sent; when the answer is lost after the message left, or comes after the limit, it says the message may not have arrived and to check before sending again.
  It never queues or retries, and it runs in the session's own scope, so past the limit the session still settles what it showed.
- Check what's waiting says how many tasks wait and work on the computer shown, names the waiting cards the record keeps and counts the rest.
  It tries the computer for up to 8 seconds (`PhoneShortcut.CHECK_LIMIT_MS`) until every first read has answered and no catch-up is being read (`PhoneSession.readsCurrent`), then answers from those fresh facts; otherwise it answers from the record, saying the computer is out of reach and the time its facts were true.
- Open a waiting card opens Infinitary on the only waiting card in the record, or on one picked from the record's cards, through the widget's card link; with no card waiting it opens Home and says so.

With no computer joined, or only the sample, each action says to open Infinitary and join a computer, as the widget does.
`PhoneShortcutTest` covers what Check what's waiting says, live and from the record, and what each end of a send says, against a stand-in computer: a send the computer accepts arriving once, a lost answer saying to check and never sending again, and a send while the computer is out of reach giving up at the limit with nothing arriving afterwards.

### Settings

Settings opens from the bar's leading button: your computer with Leave and Forget, Appearance, Devices, and the app's version.
Devices shows whether notifications are on and names this phone with its Secrets approvals ("Secrets approvals").
A page slides in from the trailing edge over `--dur-med` and Back brings the list in from the leading edge; with Android's animations removed, each move is a cut.
Appearance offers Device, Dark, Light, the built-in color themes and the computer's own themes, set on this phone only, and Swipe to decide.
Text size follows the system font scale into cards through `text-scale`, and the language is Android's per-app language on Android 13 and later and the phone's language before that.
Integrations shows once the computer has answered its connections, so a computer that refuses the read keeps it off the list.
General shows the app's version and, where the computer answers its own update, the update's row ("Updating the computer").

### Settings pages in the computer's words

Projects, Intelligence, Runbooks, Usage and Automation in Settings are the computer's own pages, as on the iPhone (`docs/ios.md`, "Settings pages in the computer's words"), listed between Appearance and Integrations in the iPhone's order.
`PhoneSettings` asks what the computer's own Settings asks, through the same `PhoneRequest` entries, and hands the answers as they came to `SettingsWords.generated.js`, the script `scripts/generate-phone-settings.ts` bundles from the computer's own row rules and words; the kit decodes each page it answers into the iPhone's page shapes (`PhoneSettingsWords.kt`).
`PhoneSettingsScript` runs that script in a WebView that loads no page and reaches no network, made with the first page asked and destroyed when the session ends, and sets its language to the catalog language the app's resources speak, matched by language and script, so Taiwan's Chinese reads `zh-Hant`.
Settings reads every page as it opens and lists a page only once all five were asked; a page the computer refuses stays off the list, a page the script cannot build keeps the one it last drew, and out of reach each keeps its last reading.
The open page reads again when the computer comes into reach and once a burst of the computer's Settings news settles (`PhoneSession.settingsRevision`); Intelligence also reads every ten seconds, Automation every thirty, and Usage as the work moves on.
The phone names `automation-several-times` and `project-file-rules` in its hello, since the script draws rules with further times and rules from a project's files, and asks a rule's dates from its own next run where the computer lists `automation-preview-rule`.
What a page changes goes through the computer's own actions: a runbook's switch, Pause, Resume, Apply, Pause all, a draft's Turn on after the computer's review, and a project's standing choices (`inf:repos:configure`); on a phone the computer lets only read, every switch and button is off, and signing in, making, changing and deleting stay on the computer.
A rule, its review and a project open over their section, and Back, Escape and the system's back close one page at a time; every row, pill, switch and button is reached with Tab and pressed with Enter or Space, and the arrow keys step a focused set of pills.
The pages carry the iPhone's accessibility ids as test tags (`settings-projects`, `usage-period`, `runbook-<id>`, `automation-rule-<id>`, `review-turn-on`, `settings-page-name` and the rest), and the `settings-pages` journey (`SettingsPagesJourney`) drives each page against a test home started with Settings data, as `PhoneJourney+SettingsPages.swift` does.
`PhoneSettingsTest` holds the reads, inputs and changes against a stand-in computer, `PhoneSettingsScriptTest` the language and answers the script is handed and gives, and `ComputerPagesTest` Back's one page at a time.

### Google in Settings

Integrations holds Google's row, as the iPhone's does (`docs/ios.md`, "Google in Settings"): who is signed in, the computer's one next step for the person's own Google client (set up again, the Google Cloud pages that mark it for agents or turn services on, sign in again for Drive), and Sign in or out.
The sign-in and Google's keys stay on the computer, which Settings reads through `inf:integrations:list` as it opens.
Google's row and the Settings pages above are ported from the community Android app by Leonardo Diego (upstream pull request #421).
`PhoneGoogle`, kept beside its session until the session ends (`PhoneHome.settings`), so a window made again by a rotation or a theme change finds a waiting sign-in still listening, holds the stage: Google's notice (the words `PhoneGoogleWords` carries from the generated contract) comes first and nothing is asked of the computer until Accept, and with no client of the person's own kept, or one Google refused, the setup comes before it, handing the client file to the computer, which keeps its secret.
Accepting asks `inf:integrations:sign-in`, which the computer answers only when the person finishes in the browser, so it never counts toward the connection's silence (`PhoneSession.changeAwaitingPerson`).
The computer's page opens in the phone's browser, and the phone listens on its own loopback address at the port the page names (`PhoneSignInReturnListener`), hands what the browser asks of it to the computer once (`inf:integrations:sign-in-return`) and answers the browser with the computer's page.
When the phone cannot listen, or the computer cannot be reached from the listener, the row asks for the address the browser ended on instead and passes it the same way; an address from another sign-in is refused and the sign-in keeps waiting.
Back from Google Cloud, the app asks the computer to check Google again and reads the connections on the computer's follow-up schedule, so the row's refusal line clears by itself.
A computer that does not take the return names the change it lacks instead of a Sign in button, and a phone that only reads can neither sign in nor arm the check.
`PhoneGoogleTest` holds the row's reading of the computer's facts, the listener on a real loopback socket and the sign-in's stages, and the `google` journey (`GoogleJourney`) drives the whole sign-in against the test home's stand-in Google, returning the browser to the phone's own listener, where the iPhone's simulator pastes the address.

### Updating the computer

Where the computer answers its own update (`inf:home-update:*`, named by its welcome or implied by the major that folded it in), Settings, General shows Infinitary on the computer: its version, and the update when one is offered.
Update reads the computer again first, then asks to confirm, naming the running work that finishes before the restart and the jobs that stop; Update later lets an update that waits on running work go, as the computer's own notice does.
The computer answers Update and Update later, with no arguments, even to a phone that only reads, so a phone and a computer on opposite sides of a release can still bring the computer up to date; any other change stays refused while reading.
Under the message box a line shows while the versions differ, the update moves on by itself or it failed, and the phone reads the update every three seconds only then.
A connection that ends while the update is saving or restarting is the restart: the line says Restarting, never Out of reach, and says the computer has not come back once `PhoneHomeUpdate.RESTART_PATIENCE_MS` has passed; coming back ends it and the update is read again.
`PhoneHomeUpdateTest` and the session's update tests in `PhoneSessionTest` hold the steps, the confirmation, the read-only gate and the restart.

### Secrets approvals

The phone approves a secret's use the way the iPhone does (`docs/secrets.md`, "Remote decisions"; `PhoneSecrets.swift` and `ApprovalKey.swift`), with Android's own pieces.
The kit's `PhoneSecrets` reads `inf:secrets:approvals` on each reach and each `inf:secrets:changed` push, offers the phone's key through `inf:secrets:enroll` when the person turns on Approves secret uses in Settings, Devices or the computer asks (`asked`), and decides through `inf:secrets:decide`.
It keeps the iPhone's standings (unavailable, none, damaged, offered, enrolled, replaced) and its refusal words.
The hello lists `phone-secret-approvals`, which says this app can offer a key and sign a decision; it says `android` to every computer already.

- **The key** is an EC P-256 key in Android Keystore, in StrongBox where the phone has one and otherwise its trusted environment (`KeystoreVault`).
  It is usable only after the person confirms each signature: a strong biometric or the screen lock on Android 11 and later, a strong biometric on Android 10.
  A key in software is refused on a phone, and a phone with no screen lock keeps none; only a debuggable build on an emulator, which has no secure hardware, may keep one, as the iPhone simulator does.
  A record that names a key the Keystore dropped, as when the screen lock was removed, is damaged: Settings offers Set up approvals again, which replaces only that record, under a new device name the computer confirms like a first key.
- **The signature** is ECDSA P-256 over SHA-256, DER, base64, over the bytes of the generated `PhoneDecision.message`.
  `BiometricPrompt` signs through a `CryptoObject` for each decision, with a fresh prompt that names what the Allow gives; a prompt that is cancelled or fails sends nothing.
- **Approval cards.**
  A card the computer holds a waiting use for answers by its choices' passes: `allow-once:` confirms and signs, `deny:` refuses with no key, and any other choice says to do it on the computer and is drawn as a small link after the card's note, so the choices made here keep one row.
  On a phone that is not enrolled, Only this time says to turn on Approves secret uses.
  A card that lists several uses is one decision the phone's signature cannot cover, so Not now is the card's own choice, which refuses every row, and Only this time is made on the computer.
  Typing a secret's value on the phone, Bring into Secrets and Allow for this task stay on the computer.
- **Settings, Devices** shows Secrets approvals while the computer offers Secrets: the Approves secret uses switch, the eight-digit code to compare with the computer's card, that this phone can allow uses, and Set up approvals again for a damaged record.
  Turning it off is the computer's, which confirms that too.

`PhoneSecretsTest` holds the rules: the bytes of the iPhone kit's `secrets.json` challenge, the standings, which choice signs, refuses or says where to go, and the replacement of a damaged or refused key; `KeystoreVaultTest` holds that a key the Keystore invalidated reads as damaged.
The Keystore and the prompt are tried on the emulators, where `adb shell locksettings set-pin` gives the screen lock that confirms each Allow.

### Keyboard

| Keys | Does |
| --- | --- |
| Ctrl+1, Ctrl+2, Ctrl+3 | Home, Tasks, Activity |
| Ctrl+Shift+F | Search Tasks |
| Ctrl+Shift+P | The project filter |
| Ctrl+Shift+[ and Ctrl+Shift+] | The previous and next card, going round past either end |
| Ctrl+Alt+Shift+] | The next new card |
| Ctrl+Z | Undo a thrown choice while it is held (Swipe to decide); a focused text field takes Ctrl+Z for its own typing first |
| Ctrl+J, Ctrl+Shift+J | The next, the previous question of the card in front |
| Ctrl+Shift+M | Put the card in front aside |
| Ctrl+\ | Turn the shown card over to its thread, and back |
| Ctrl+, | Settings |
| Ctrl+I | Your computer |
| Ctrl+Enter | Send the message box or the Steer box, or queue the note and send the reply from the note editor |
| Return in the note editor | Queue the note |
| Ctrl+C in the Crewmate tab | Stop |
| Context-menu key on a row | Open record, Pin and the row's moves |
| Arrow keys on the theme tiles | Pick a theme |
| Left and right arrows on a Settings page's choices | Step the choice |
| Escape | Close the record or the sheet on top; in the note editor, cancel an empty note, or show the discard hint when it holds words |

The Meta key works in place of Ctrl, except for Stop and the card chords with Shift and a bracket, which Android 15 keeps from the app, and every control is reached with Tab and pressed with Enter or Space.

### The crew scene

The crew scene draws on its own `SurfaceView` with its own render thread and `Choreographer` clock, so a slow scene frame never stalls a swipe or a tap on the Compose screens.
Its painters port the iPhone's (`PhoneCharacter`, `PhoneCrewPainter`, `Character*`, `PhoneScene*`) and keep replaying the desktop's traces from `generate-phone-scene.ts`.
A GLES 3.0 pen ports the iPhone's GPU pen and its shaders, and an `android.graphics.Canvas` pen is its reference; the two agree on at least 99.5% of pixels within 4/255, as on the iPhone.
The scene asks for its frame rate with `Surface.setFrameRate`, reports its work to an ADPF performance hint session on Android 12 and later, and reads the thermal headroom on Android 11 and later, or the thermal status on Android 10 and on a phone that gives no headroom forecast.
Home shows the scene under the whole window while no card is on its stage, as the iPhone does; `SceneRenderer` owns the thread, `CrewSceneHost` keeps it for as long as Home lives, and `SceneRendererThreadTest` holds that a stalled main thread never stops it.
The first second after the surface arrives is never judged late, while the pen builds its programs, and neither is the first frame after the scene rested.
The scene groups the crew as the computer's Appearance says, as the iPhone's does (`docs/crew-orbits.md`, "Grouping by project"): the phone reads the choice on reach (`inf:settings:crew-grouping:get`) from a computer that lists `crew-grouping` and follows the preferences push, an older computer groups by computer, and each new connection seats the crew afresh.
As on the iPhone, the first character a person sees after joining greets them, the scene a person's own presses uncover by emptying the stage fidgets once, and every shown character plays the emotes the computer's first mate plays.
The level it settles at is kept in the app's preferences for the next start and handed to the computer's diagnostics where sharing is on (`docs/sharing.md`).

The scene steps through four quality levels by measured frame time and heat, never by a list of phone models.
A level changes softness and smoothness, never the crew's formation, paths or state colors.

| Level | Frame rate | How it draws |
| --- | --- | --- |
| Full | up to 120 Hz | Every effect, as on the iPhone |
| Light | 60 Hz | Glow blurred at half size |
| Lean | 30 Hz | Glow from pre-drawn sprites, no blur passes; Battery Saver caps the scene here |
| Still | one frame | One settled frame, when animations are removed, the scene is hidden or the app is in the background |

It steps down after 3 late frames in 2 seconds, or when the thermal headroom passes 0.75.
It steps up after 20 seconds with no late frame and headroom under 0.5, and each phone starts at the last level it held steady.
A level that held 20 seconds is settled before that moment's step up can move it, so a phone that drops back from each try at the level above still settles at its own.
A frame is late against the level's interval or the display's own current one, whichever is longer, so a fast display held at 60 Hz does not step Full down.
These thresholds are starting values that the emulator tiers tune.

### Floating surfaces

The iPhone draws Liquid Glass on four surfaces: the top strip, the floating message box, the notices (a change taken back and a new card) and sheets.
On Android those four are frosted, blurred and tinted, on Android 12 and later while the scene holds Full or Light; everywhere else, and whenever Android turns window blur off, they draw the solid panel the iPhone draws before iOS 26 (the captain's glass answer on INF-10335).
The strip, the message box and the notices blur the screen under them with Haze; a sheet blurs what lies behind its window with Android's window blur.
A view cannot blur a `SurfaceView`'s pixels, so over the crew scene the scene's own pen blurs and tints the region under each floating surface, which then draws only its border.
Home also draws the solid panel while it keeps a card body taller than the GPU's largest texture (`PhoneGpu`): the frost draws the screen under it in an offscreen layer, where Android cannot fit such a WebView and ends the app.
Both looks are pictured in the checks.
The app keeps Infinitary's own tokens, fonts and color themes and does not use Dynamic Color; the design skill's `components/devices/PhoneView.prompt.md` gains an Android section before the first screen is built.
Every control shows its press as a ripple in the theme's text color, inside the control's own shape, so a press reads on the dark themes as well as the light.

## Quality without a phone of our own

The crew owns no Android phone, so the app's quality rests on emulators and Google Play's free pre-launch report (the captain's devices answer on INF-10335).
No paid cloud phone lab runs; adding one waits for a new answer from the captain.

1. **Logic tests** run on the JVM and replay the iPhone kit's fixtures and the Android outputs of the phone generators, on every Android change.
2. **Screen pictures** are taken with Roborazzi in light and dark, in Arabic, at 200% font size, and at compact, wide and folded sizes, on every Android change; they are the before and after pictures each changed view needs (`docs/testing.md`, "Capturing pictures of a change").
3. **Emulator journeys** drive whole flows with Compose UI tests against a disposable desktop home launched through `tests/e2e/launch.ts`, on request, dealt into jobs by the parts a change reaches.
4. **Emulator tiers** stand in for a low, mid, high, foldable and tablet phone by memory, screen size and refresh rate, and hold the scene to its level and frame budget; an emulator draws with neither a real phone's graphics driver nor its heat, so these budgets catch regressions, not every phone's behavior.
5. **Play's pre-launch report** installs every uploaded build on Google's own phones and reports crashes, ANRs, accessibility warnings and screenshots.
6. **The closed test** brings people from issue #201 onto the app from Phase 1, and Android vitals report their crash and ANR rates.

## CI and releases

The Android lane is `android.yml` on GitHub's free `ubuntu-24.04` runners: it runs on request and from releases, never on pull requests, as `phone.yml` does.
It takes no time from the phone Macs, and Android jobs never go to their queues.
`android/**` stays out of the desktop's branch check and `main`'s full check, as `ios/**` does.
The swept batch runs the logic tests and pictures when a batch member changes `android/` or a phone generator; journeys stay on request.
How a task requests it and how its journeys are chosen is `docs/testing.md`'s, "The Android check on request".

## Releases on Google Play

`.github/workflows/android-release.yml` is dispatched from merged `main` with a numeric Android `version`, such as `0.1.0`; a dispatch from a branch is refused before anything is built.
Every job runs on GitHub's free `ubuntu-24.04` runners and checks out the commit the dispatch recorded; none takes a Mac.
The version code is the workflow's run number, so every upload has a new one, and Play refuses a version code it already holds.
A rerun of an upload is refused, as `ios-release.yml` refuses one, by the bundle job itself before it lays out the upload key, since rerunning failed jobs keeps the first attempt's request checks.
An upload whose outcome is unknown is never sent again: Play Console's internal track shows what it holds, and a new request uploads under a new version code.
`scripts/android-release.ts` runs each step.

An upload runs four jobs in order, each only after the one before passed:

1. **Android checks.**
   The whole Android lane, `android.yml`, at the recorded commit, with every emulator journey part.
2. **The bundle.**
   `:app:bundleRelease` builds the release app bundle with R8 in full mode and resource shrinking, and with the Baseline Profiles the libraries ship, such as Compose's, and the app's own once it writes one.
   The build signs it with the upload key, and a check refuses a bundle that `jarsigner` does not verify, or one without a Baseline Profile or the R8 mapping Play needs to read its crash reports.
   Gradle Play Publisher then uploads it to Play's internal track through the service account.
   The signed bundle is kept as the run's artifact for 14 days; it holds no secret.
3. **The internal track.**
   The job reads Play's internal track back and passes only when it holds the build's version code in a completed release.
   Play offers no API for the pre-launch report, so the run's summary says where to read it: Play Console, Test and release, Pre-launch report, about an hour after the upload.
4. **The tag.**
   The build's source commit is tagged `android-v<version>`, apart from the desktop's `v<version>` and the iPhone's `phone-v<version>`, as "The phone's tag" in `docs/ios.md` says; it is the only job whose token may write.

Play App Signing holds the key the installed app is signed with, so the upload key only proves that an upload came from this project, and Google can replace a lost one.
The upload key and the service account's key are kept in Infinitary's Secrets and copied to the `android-release` environment, which only `main` may use; only the bundle, internal track and move jobs name it, and the bundle job reads `main`'s Gradle cache without writing one.

A move sends a build the internal track already holds to the closed test (Play's `alpha` track) or to production: dispatch with `move` and `build`, the upload run's number.
Each move asks the captain first, as TestFlight's external groups and the App Store do.
The move job checks the listing, publishes it from `packaging/play-store/` and moves the build in one committed edit; Play reviews the build before testers or people get it.
The closed test's testers are the people from issue #201, as a Google Group the crew makes and adds to the closed track in Play Console in the task's browser, after the captain signs in and on their yes.

A view-breaking desktop release waits for the Android build as well as the iPhone's (`docs/alpha.md`, "The phone goes first").

### The one-time Play setup

The crew does the setup after merge; the captain gives only the sign-ins and the consents each step names.

1. The captain signs in to Play Console and Google Cloud in the task's browser.
2. In Play Console, the crew creates the app **Infinitary** with the package `com.getinfinitary.app`, and accepts Play App Signing on the captain's yes.
3. The crew makes the upload key, a PKCS #12 keystore whose one key has the alias `upload` and the same password as the store, inside an `infinitary-secrets-axi bring` run, which keeps the keystore and its password in Infinitary's Secrets without any agent seeing them.
4. In Google Cloud, the crew makes a service account and keeps its JSON key in Secrets the same way, then invites it in Play Console's Users and permissions with release permission for this app only.
5. On the repository, the crew creates the `android-release` environment through GitHub's API, allows deployments only from `main`, and sets `ANDROID_UPLOAD_KEYSTORE` (the keystore in base64), `ANDROID_UPLOAD_KEY_PASSWORD` and `PLAY_SERVICE_ACCOUNT_JSON` from Secrets with `infinitary-secrets-axi inject`.
6. Play takes a new app's first bundle only from Play Console: the crew dispatches with `hand_upload`, which builds, checks and keeps the signed bundle without sending it, and uploads that bundle to the internal track in the task's browser.
   Every later upload goes through the workflow.

### The listing

`packaging/play-store/` keeps the store listing in the layout Gradle Play Publisher reads: each catalog language's title, short description and full description, and the icon and feature graphic.
`packaging/play-store/README.md` says where each part comes from.
A move refuses a listing with fewer than two phone screenshots; they join the listing with the Phase 1 screens.
Once a production move is live in Play, `GOOGLE_PLAY_PAGE` in `src/shared/sitePages.ts` gets the listing's address, so the desktop's Get the app step and `infinitary link --phone` name Google Play beside the App Store.

## The parity ledger

Every part of the iPhone's check (`PHONE_PARTS` in `scripts/phone-test-plan.ts`) has a row here.
The Android column names the part's Android journey once it exists, or the phase that builds it until then.
A part the iPhone gains adds a row in the same change, and a part the Android app gains replaces its phase with its journey.
If the journey needs a feature another task has not built, keep the phase first in the Android cell, then write `pending` and the owning task's key.
That task adds the passing emulator journey with its feature and replaces the pending entry with the journey's class name.
The ledger is empty when every row names a journey, which is the Phase 3 gate.
`HomesJourney`, `AddressJourney`, `PushJourney`, `GoogleJourney`, `SettingsPagesJourney`, `CardsPlaceJourney`, `CardsNotesJourney`, `CardsDraftsJourney` and `CardsCarriedJourney` and `CardsSwipeJourney` run locally against a test home, not covered in CI: the Android check's emulator jobs start no test home yet, and these journeys skip themselves without one (`docs/android-build.md`, "Journeys that join a test home", and "Test homes" for the four card journeys).
`KeyboardPinnedJourney`, `KeyboardScrollingJourney`, `KeyboardWaysOutJourney` and `BodyFieldJourney` are run locally the same way, against a test home joined by link (`docs/android-build.md`, "Test homes").

| iPhone part | iPhone test | Android |
| --- | --- | --- |
| `join-read` | `testJoinAndRead` | Phase 1 |
| `join-activity` | `testActivityAndCatchUp` | Phase 1 |
| `join-away` | `testAwayLeaveAndRemoved` | Phase 1 |
| `task-updates-bottom` | `testTaskListStartAtBottom` | Phase 1 |
| `task-updates-middle` | `testTaskListStartInMiddle` | Phase 1 |
| `task-updates-finish` | `testTaskListFamilyFinishes` | Phase 1 |
| `task-updates-start` | `testTaskListFamilyStarts` | Phase 1 |
| `task-updates-finish-middle` | `testTaskListFamilyFinishesInMiddle` | Phase 1 |
| `task-updates-open-done` | `testTaskListOpensDoneAtBottom` | Phase 1 |
| `task-updates-short` | `testTaskListShortListKeepsPosition` | Phase 1 |
| `task-updates-finish-short` | `testTaskListFamilyFinishesToFit` | Phase 1 |
| `talk-drafts` | `testDraftsAcrossHomes` | Phase 1 |
| `cards-merge` | `testMergeCard` | `CardsMergeJourney` |
| `cards-files` | `testCardFiles` | Phase 2 |
| `task-files` | `testTaskFiles` | Phase 2 |
| `cards-form` | `testCardForm` | `CardsFormJourney` |
| `cards-media` | `testCardMediaAndBody` | `CardsMediaJourney` |
| `address` | `testJoinByAddress` | `AddressJourney` |
| `pick` | `testMenuPickSurvivesAWorkspaceRedraw` | Phase 1 |
| `cards-revise` | `testRevisionKeepsTheThreadShowing` | Phase 1 |
| `cards-top-bar` | `testCardTopBar` | Phase 1 |
| `cards-revised-scroll` | `testRevisedCardScrollsToItsChoices` | Phase 1 |
| `project-filter` | `testProjectFilter` | Phase 1 |
| `project-filter-cards` | `testProjectFilterCards` | Phase 1 |
| `tasks-rest` | `testTasksRestAtWorkingsEnd` | Phase 1 |
| `scene-drift` | `testFirstMateStaysWhereDraggedAfterCards` | Phase 1 |
| `cards-new` | `testNewCardsWalk` | `CardsNewJourney` |
| `cards-reader` | `testReaderCardUnsafeLine` | Phase 1 |
| `cards-edges` | `testCardRowEdges` | `CardRowEdgesJourney` |
| `cards-swipe` | `testCardsSwipeToDecide` | `CardsSwipeJourney` |
| `cards-place` | `testThreadKeepsItsPlace` | `CardsPlaceJourney` |
| `cards-notes` | `testCardNotes` | `CardsNotesJourney` |
| `cards-diagram` | `testCardDiagramCover` | `CardsDiagramJourney` |
| `cards-secret` | `testSecretAskKeptFromPhone` | Phase 2 |
| `cards-secret-bring` | `testSecretBringFromPhone` | Phase 2 |
| `cards-drafts` | `testCardDrafts` | `CardsDraftsJourney` |
| `cards-run` | `testRunCard` | `CardsRunJourney` |
| `cards-reads` | `testCardLiveReads` | `CardsReadsJourney` |
| `keyboard-pinned` | `testKeyboardOverPinnedCard` | `KeyboardPinnedJourney` |
| `keyboard-scrolling` | `testKeyboardOverScrollingCard` | `KeyboardScrollingJourney` |
| `keyboard-ways-out` | `testKeyboardWaysOut` | `KeyboardWaysOutJourney` |
| `body-field` | `testCardBodyFieldKeyboard` | `BodyFieldJourney` |
| `card-questions` | `testCardQuestionSteps` | `CardQuestionsJourney` |
| `google` | `testGoogleSignInAndOut` | `GoogleJourney` |
| `settings-pages` | `testSettingsPages` | `SettingsPagesJourney` |
| `languages` | `testLanguages` | Phase 1 |
| `sample` | `testSample` | `SampleJourney` |
| `panels-files` | `testPanelFiles` | Phase 2 |
| `panels` | `testPanelsTab` | Phase 2 |
| `fold` | `testLayoutFollowsTheFold` | Phase 3 |
| `take-over` | `testTakeOverFromThePhone` | Phase 2 |
| `move-reach` | `testMoveReachFromThePhone` | Phase 2 |
| `push` | `testCardPushes` | `PushJourney` |
| `homes` | `testSeveralComputers` | `HomesJourney` |
| `weak-link` | `PhoneWeakLinkTests` (kit tests) | Phase 1, as JVM kit tests |
| `sent-rows` | `testSentPicturesAndFiles` | Phase 2 |
| `tailscale` | `testTailscaleInApp` | Phase 2 |
| `talk-tasks` | `testTasksAndSteer` | Phase 1 |
| `cards-carried` | `testCardChoiceCarries` | `CardsCarriedJourney` |
| `talk-compose` | `testComposeAndSend` | Phase 1 |
| `rest` | `testCharacterAndPastChoices` | Phase 1 |

A journey that joins a test home (`CardJourney`'s parts: `CardQuestionsJourney`, `CardsMergeJourney`, `CardsFormJourney`, `CardsMediaJourney`, `CardsReadsJourney`, `CardsRunJourney`, `CardsDiagramJourney`, `CardsPlaceJourney`, `CardsNotesJourney`, `CardsDraftsJourney` and `CardsCarriedJourney`) is run locally against one (`docs/android-build.md`, "Test homes") and is not covered in CI: the fork's GitHub Actions are off, and the Android check starts no test home, so there it skips.

The approved exceptions have no part in `PHONE_PARTS` beyond `sample` and `cards-swipe`: the widget and app shortcuts are checked by their own tests, `PhoneGlanceTest`, `GlanceWriterTest`, `GlanceWidgetTest` and `PhoneShortcutTest`, as `PhoneGlanceTests` and `PhoneShortcutTests` check them on the iPhone.
