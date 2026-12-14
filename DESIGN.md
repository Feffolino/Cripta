# Cripta design

How the app looks and why. Product context is in [PRODUCT.md](PRODUCT.md); tokens live in
`app/src/main/kotlin/com/cripta/app/ui/theme/`.

## World

Calm, discreet, dark-first. A private safe for one owner, used in short sessions, often in public.
Since November 2026 the app follows the **Cripta Design System** (the separate
`Cripta-design-system` project: tokens, components, the 19 example screens); this file describes
that look as built, and it is the official one. It keeps the original colours (near-black layered
surfaces, one calm blue accent) with new type (Manrope), shapes, icons (Tabler) and screens.
The app icon (keyhole cut out of a circle, `ic_cripta_logo`) is `#5B8DEF` on `#0E1116`; the lock
screen shows the same mark tinted with the theme accent. If the palette changes, change only those two icon colours.

## Colour

| Role | Dark | Light |
|---|---|---|
| Background | `#0A0C10` | `#F7F8FA` |
| Surface | `#12151C` | `#FFFFFF` |
| Surface container high | `#1E232E` | `#E2E7EF` |
| Accent (primary) | `#5AA9FF` | `#1D4ED8` |
| Text | `#F2F5F9` | `#0F172A` |
| Secondary text | `#98A2B3` | `#475467` |
| Error text | `#FF7A7A` | `#C62828` |
| Favourite | `#F5B041` | `#B45309` on pages and sheets, `#F5B041` on pictures |

- Restrained: neutrals plus one accent. The accent marks actions, state and section headings.
  Never one colour per category, per file type or per screen section.
- Colours come only from the theme roles; no hex values in screens. Exceptions: the player's black
  stage and tag colours.
- Tag and folder colours are the user's and share one palette, `TagPalette`: twelve pastel hues in
  OKLCH at lightness 0.86 and a soft chroma (0.10 at most), the first the accent's own blue
  (`#B9D2FF`), then indigo, purple, pink, red, orange, amber, lime, green, teal, cyan and a
  blue-tinted slate; black reads on each at 13:1 or more. Before the presets, in the first slot, both editors offer "Altro", a
  round rainbow that opens a colour of the user's own (a pill sample, then hue, saturation and brightness sliders on gradient tracks, or the code typed); it is
  saved as a plain ARGB value like a preset; presets of earlier palettes move to the current ones
  once (`FormerPresetColors`, database versions 36 and 37).
- **One hue, several tones** (`tagTones` in `ui/theme/TagTones.kt`). A tag or folder saves one
  colour (a plain ARGB value, never changed); the app takes its OKLCH hue and draws the tone that
  suits the place, so a pastel never glares on the dark pages nor vanishes on the light ones:
  - *container*, the ground of a tag pill, of an empty folder and the veil on the pictures that
    peek out behind a folder's cover: `oklch(0.32 0.06 H)` dark, `oklch(0.90 0.06 H)` light;
  - *on container*, the text and signs on it: `oklch(0.88 0.08 H)` dark, `oklch(0.40 0.12 H)`
    light (about 8.8:1 and 6.8:1);
  - *mark*, a small sign of the colour on a page (the dot of an Off pill, a colour swatch, the dot
    of a folder without an emoji, the folder symbol): `oklch(0.80 0.11 H)` dark with a near-black
    (`#0A0C10`) tick or letter, `oklch(0.55 0.14 H)` light with a white one;
  - *pastel*, the saved preset itself (L 0.86), only on covers: the marks with an acronym and the
    "Pillole piene", with a thin dark rim (`rgba(10,12,16,0.45)`, 1.5dp) and a soft shadow
    (0 1px 3px at 35%), black text.
  Chroma is trimmed where sRGB cannot hold it. The slate keeps 35% of the chroma (a tinted grey);
  a colour of the user's own keeps its share of a preset's chroma (its own over 0.10, at most all
  of it), so a grey stays grey, and its pastel is its hue at L 0.86.
- Anything drawn over a picture (length, star, play mark, people's faces, the watched bar) sits on
  the dark glass `OnImageGlass` (black at 55%: the design system's 40% plus blur, darker here so
  white text keeps 4.5:1 without the blur), never on a gradient over the whole cover. Tags over a picture are the one
  exception: their pastel, at 90% on the glass or in full (see Covers).

## Type

Manrope (OFL, licence in `assets/licenses/`), as static instances 400 / 500 / 600 / 700 / 800 in
`res/font/` (the variable file rendered its 200 default instance: thin text). Tabular figures in
every style (counts, sizes and durations line up). The scale (`Type.kt`):

| Style | Size / line | Weight | Use |
|---|---|---|---|
| `DisplayStyle` | 34 / 40 | 800 | name on the lock screen, empty states |
| `HeadlineStyle` | 26 / 32 | 700 | tab titles next to the app mark (`HeaderTitle`) |
| `FigureStyle` | 26 / 30 | 700 | summary figures (Home strip, details panel) |
| `HeadingStyle` | 13 / 18 | 700 | section headings, accent colour, marked as heading |
| `titleLarge` | 20 / 26 | 700 | dialog titles, a pushed page's top bar |
| `titleMedium` | 16 / 22 | 700 | sheet headings, a large cover's title |
| `bodyLarge` | 16 / 22 | 600 | row titles |
| `bodyMedium` | 14 / 20 | 500 | running text, page intros, dialog bodies |
| `bodySmall` | 12 / 16 | 500 | captions under a row title and under covers |

- A row title's caption sits 2dp under it, secondary colour: the pair reads as one item.
- Counts are written with thousands separators (`formatCount`: 1.234).
- **Words are never split.** A line may end between words, never inside one (`ui/components/WholeWords.kt`).
  The theme's typography is `CriptaTypography.wholeWords()` (no hyphenation; titles break at balanced
  points). Short text in a tight space is a `WholeWordText` (it steps down to 70-85% of its size, then
  is cut at the end, before a word would break); a one-line label is a `LabelText`; buttons side by side
  are a `ButtonRowOrColumn` or each label a `ButtonText` (two lines between words, else one shrunk line);
  a number keeps its unit with a no-break space (`formatBytes` writes "3.1\u00A0MB", `joinUnits()` does
  it for other strings); a long file name breaks only after `_ - . / \` (`breakableName()`). A hyphenated
  name that must stay whole uses U+2011. `WholeWordsLayoutTest` checks the shared components at 320 and
  360dp wide, font scale 1.0 and 2.0 with `TextLayoutResult.splitsAWord()`; the screens are checked on a device.

## Icons

Tabler Icons v3.49.0 (MIT, licence in `assets/licenses/`), outline, converted to vector drawables
`res/drawable/tabler_*.xml` and reached only through `ui/theme/CriptaIcons.kt` (properties keep the
Material names). The navigation bar shows the outline at rest and the filled glyph on the current
tab. The player's Media3 transport icons are Tabler too (`res/values/exo_controls_tabler.xml`).
Tags and folders show Fluent Emoji Flat instead, in colour (see Components).

## Structure

- **No borders and no bordered containers** around pages, sections, groups or list entries. No
  separator lines as structure. A group is a heading plus space: more space above a heading than
  below it.
- Settings: plain rows (neutral icon, title, caption); sections inside a page are
  `Section(title, description)` (the description 4dp under its heading, the options 10dp further,
  32dp between sections); pages are grouped as Preferenze / I tuoi dati / App. A page about one
  feature (Persone, Intro e finale) opens with `PageIntro`: a sentence on what it does, no heading
  repeating the top bar, its state and main action; then its settings; last "Manutenzione", where
  rare actions are text buttons and the one that throws work away is a `DestructiveButton`.
- Filled tonal surfaces are allowed for things that are one object (the Home summary strip, the
  search pill, sheets, dialogs), never to frame a group of options.
- Borders exist only as state markers: selection rings and checks on covers, the chosen colour,
  icon or face in a picker, the folder highlighted while dragging onto it, the face marked on a
  frame in the people suggestions.
- Top bars are the page itself (same background) and lift one tier only when content scrolls under
  them (`criptaTopBarColors(lifted)`, from the list's real position, so a page opening already
  scrolled shows the lifted bar at once). Anything fixed between the bar and the list (search,
  chips, banners, strips) is one header with the bar (`LiftedHeader`): it lifts with it, never the
  bar alone, and its tonal pieces step one tier up (`tonalContainer()`). The navigation bar floats
  (see Floating layer).
- Counted figures are lines, not tiles: `CountRow` (label left, "1.234 di 5.678" right, optional
  bar). Side-by-side tiles cut 4-digit numbers.

## Shape

- Radii: sm 10, md 14, cover 16, lg 22, sheet 28 dp (`CriptaShapes`, `RadiusSm`…`RadiusSheet`).
  Buttons, chips, tags, single-line fields, badges and the navigation indicator are fully round.
- Covers: `CoverShape` (16dp) in grids, shelves, pickers and folder stacks; `CoverShapeSmall`
  (10dp) in list rows and small previews.
- Selected cover: a 3dp accent ring 6dp inside the cover's edge and a plain check.

## Components

- **Tags: one component, `TagPill`** (`ui/components/TagPill.kt`), sizes Small (covers, list rows,
  Home), Medium (pickers, filters, settings library, downloader), Large (viewer quick bar). Colour means "on":
  Plain (a tag shown on a file) is the container tone of the tag's hue with its on-container text;
  On (assigned, filtered) is the same plus a tick, so it reads
  apart from Off even with tag colours off. The tick takes the room of the dot, the pin or the
  tag's icon: turning a tag on or off never changes the pill's width (nothing after it moves). Over a picture (`onImage = true`) the pill is
  the tag's pastel at 90% on the dark glass, with a 1dp rim of the pastel at 85%, black text. Off
  is neutral with muted text and only a dot in the mark tone (or the tag's icon at 55%).
  Excluded: neutral, strike-through, "no" sign. "+N" is `MoreTagsPill`. The text is never given
  a weight (it would measure to nothing in a LazyRow).
- **Tag icons** (`ui/tagicons/`): Fluent Emoji Flat by Microsoft (MIT, licence in
  `assets/tagicons/`), about 1,480 emoji drawn in their own colours, before the name in place of the
  colour dot. They are never tinted: not by the tag colour, the text colour or the state, and tag
  colours off (Impostazioni › Etichette) leave them as they are. An emoji is never drawn on a
  circle, anywhere: not in the pill, not on a cover mark, not on a folder (the pill and the cover
  mark always change together). In the pill it sits straight on the ground, 18dp (Medium, Large)
  or 14dp (Small), no shadow: a Plain pill shows it in full, Off at 55% opacity, On and Excluded
  put the tick or the "no" sign in its place; over a picture it is as in the other states. On a
  folder it stands alone (see Folders). The set has no skin tones and leaves out the abstract signs, the arrows, the keycaps and
  the few drawings that need a filter or are too detailed for 14 to 18dp (`scripts/tagicons.py`
  builds it from the npm package, with the names and keywords in the twelve languages from Unicode
  CLDR). Icon names saved by earlier versions (Tabler's, Fluent's) still lead to their closest
  emoji (`legacy.txt`, `TagIcons.migrationResolver`). Both editors offer icons fitting the tag or folder name in the app language and
  English, common icons, and a searchable list. Folder customisation shows the search and results
  beside its colour controls. On a cover a tag shows only its symbol or its
  acronym, never the full name, in one of two looks (Impostazioni › Etichette › Sulle copertine,
  `CoverTagStyle`): **Bollini** (default), slots of one size (22dp, 18dp on small covers): a tag
  with an emoji (its icon, or an alias that is an emoji) shows the emoji alone, in colour, 20dp in
  the 22dp slot, with no rim, halo or shadow of its own; any other shows its alias (two
  characters at most), else its initial, black on a round mark in its pastel; **Pillole piene**,
  pills with the icon and alias on the pastel. Pastel marks are opaque, with the thin dark rim and
  the soft shadow (`coverMarkFill`, `coverMarkInk`); with tag colours off they take the blue
  preset (`#B9D2FF`). Marks are 4dp apart, 8dp from the cover's edges, and pack from the bottom
  edge (full rows below, the short one on top) in up to 3 rows, then a white "+N" (no glass)
  ends the top row (`packCoverRows`).
- **Cover tray** (`CoverTray`, geometry in `ui/vault/CoverTray.kt`): every cover's marks sit on
  one dark frosted tray, which is what holds a dark emoji on a dark picture: `#0A0C10` at 30%
  (`TrayInk`) over the cover's own picture blurred 8dp (`TrayFrost`; the same image, crop and
  centre, shifted so it lines up; no picture yet, the dark alone), 3dp padding round every mark,
  14dp radius, no rim. It is one block for all rows, stepped to their widths (the union of one
  rectangle per row, each as wide as its marks plus the padding), so nothing empty sits beside a
  shorter row; outer corners take the 14dp radius and inner (concave) corners are filleted the
  same, less where a step is too short (`trayRects`, `trayOutline`, `roundedOutline`). It is
  masked to its outline, not clipped, so the curves stay smooth. Both looks use it, pills too.
  "Dimensione delle etichette" (Piccola 0.8×, Media 1×, Grande 1.2×, `coverTagScale`) scales emoji, slot, pill,
  gaps, padding and radius together, never the 8dp margin: smaller marks fit more to a row.
  The tag editor's sample (`CoverMarkSample`) shows the one mark on the tray of a one-mark row
  (dark only: its cover is a plain tile), in the covers' look and size.
- **Covers** (`ThumbBox`, `MediaThumb`, `CoverThumb`): layout unchanged (name and caption under
  the cover, tags along its bottom edge), but only the essentials go on the picture: tags, the
  favourite star and the faces of the people in the media (top left, up to three then "+N", size
  and on/off in Impostazioni › Aspetto; on Home they follow "Persone in Home": hidden, or blurred
  until the people row is touched, and again 30 s later), the video length (top right) or a play mark, the watched
  bar. No quality badge (4K/HD/SD) and no shade over the image. Notes, texts and documents
  show their content: a light sheet with the first lines (the first in bold when it reads as a
  title); a PDF its first page. So do the folders holding them.
- **People**: the people page (grid of round faces, filters as chips, order from the top bar in a
  sheet like the files' filter sheet: the key as chips, the direction as a segmented control;
  starred people are first whatever the order, hidden ones last) leads to each person's **profile** page: face (tap to pick another among those found), name (a pencil beside it renames), star,
  notes and links as plain fields, the suggestions, then the media. **Suggestions** ("Forse è …")
  are one face at a time, full screen, swiped up like a feed (the frame takes the free space, the
  two faces side by side under it, "No" and "È …" across the width; an answer glides to the next
  and the answered page stays, marked; after a yes the faces ahead are looked for again with the
  new face; Back from a video returns to the same face; the face shows large while its frame
  loads), most alike first, the face found next to the person's own, the whole frame with the face
  ringed (tap to play from there) and "È …" / "Non è lui/lei": nothing is added without a yes.
  In a media's details a long press selects faces (ring and tick on the face): "Stessa persona"
  joins faces of one person into one row, "Elimina" removes faces found by mistake; "Annulla"
  stays under the list for a few seconds (the details sheet hides the snackbar). "Non è un volto"
  also leaves similar faces out of every new analysis. Faces seen in one frame or blurry fold
  under "Altri N volti poco chiari". "Chi è?" offers "Dividi" (moments that are someone else) and,
  after naming a face, "Anche questi sono …?" for the alike faces of the same media. "Aggiungi un
  volto" looks up to 15 s further when the paused frame has none. Once a face of a video is
  confirmed, the video is looked at closer in the background ("Analizza meglio" in the ⋮ by
  Persone asks again, "Analizza meglio i suoi video" in a person's ⋮ for all of theirs): its other faces that are surely that person join their row, those not found
  again fold under "poco chiari", and one quiet line under the heading says what was done (and that
  "Dividi" undoes a join). Nothing is ever given to anyone by it. The people page's "Da
  sistemare" chip lists unassigned faces grouped by likeness, named or deleted a group at a time;
  it opens one group per page, full screen, swiped up like the suggestions (the frame of the face in
  view, the group's faces in a row, "Chi è?" and "Dividi" across the width, the two deletions as destructive buttons under them,
  faces seen once last); faces tapped out of a group and "Dividi" are never grouped together again. "Senza volti": a tap opens the media (swiping through the list) to add faces by hand, a long
  press says why; "Cerca più a fondo" covers them all, unreadable ones too.
  Recognition (Impostazioni › Persone): "Tutti i volti" (Da sistemare) or "Solo persone note",
  where "Da confermare" lists only faces like someone with faces in at least 2 media. The people
  grid selects as Raccolta (long press, drag over the others): star, "Unisci" (the user picks who
  stays), "Nascondi".
- **Similar media** (Impostazioni › Spazio e pulizia, "Ricerca approfondita"): one group per
  page, full screen, swiped up like "Da sistemare". The copy in view takes the free space (tap: the
  viewer, full screen, swiping through the group); under it name and figures, never on the
  picture. A line says what a tap on a copy does; then the copies in a row, each kept (ring, tick,
  "Da tenere" in the accent) or deleted (bin, "Da eliminare" in the error colour; states, never
  worded as actions): a tap switches it and
  puts it in view, a long press only shows it; the suggested one starts kept. Then the tags the
  kept copy will have (those coming from deleted copies marked +), "Perché è consigliata" (the
  suggested copy against another: "Conta di più", then "Anche", tags that never decide, the slide
  comparison and both in the viewer), "Tieni N, elimina M" across the width and "Non sono
  simili" (remembered: never grouped again). No confirmation with the trash on, "Annulla" at the
  bottom; the last page says what was freed.
- **Exact duplicates** (same place): each group a `titleMedium` heading ("N copie identiche · size ·
  recuperabili …"), the suggested copy and why, the copies side by side, each with two full-size
  buttons under it, "Tieni solo questa" (tonal) and "Elimina questa copia" (`DestructiveButton`),
  never a bare bin; the group's one filled button keeps the suggested copy. Copies are feminine in
  Italian throughout ("consigliata"). The duplicate pages are dialogs: they are drawn only while
  Settings is the current page, so a video opened from them (the viewer) is never covered.
- **Folders** (`FolderMosaic`): a stack — the cover in front (chosen from the folder menu,
  "Scegli la copertina", else the newest file), the next two pictures peeking above it, veiled by
  the folder's container tone (60% the far one, 45% the near one; the container alone when there
  are none). An empty folder is its container with its emoji (or the folder symbol in the mark
  tone) alone, 48dp. Under the cover the folder's emoji alone, 20dp, never on a disc, or a 10dp
  dot in its mark tone when it has no emoji; a folder without a colour takes the accent's quiet
  tones. Star and count go with the name underneath, never on the picture. No "more" button: actions are on long-press,
  so the name keeps the whole width. In Raccolta and inside a folder the folders are a grid
  (2 columns, 4 in landscape) above the files, under a permanent search and quick chips (Foto,
  Video, Altro, Preferiti); the files follow under a "File" heading. The quick chips and the
  active-filter chips fold away with the finger as the grid scrolls down and unfold with it on the
  way up, pixel for pixel (never a timed show/hide that holds the content still); released halfway,
  they finish toward the nearer end. Typing a name in the search
  also shows the people it matches under the field (68dp faces, name below): a tap filters by that
  person and clears the text. The filter sheet's people follow the People page's order. The filter
  sheet opens with the order (short, most used), then type, people and the two switches, the tag
  library (it can be long) after them, the saved filters last. With Impostazioni › Aspetto ›
  "Cartelle in una riga" (off by default) the folders are one row scrolling sideways instead,
  fixed-width covers, so the files start right below however many folders there are.
- **Home**: search pill, the summary strip (Foto, Video and Note or Altro), "Continua" (videos
  left halfway), Persone, then the saved filters as chips. The space used is in
  Impostazioni › I tuoi dati ("Spazio usato"), not on Home: one bar for the whole phone storage
  (Cripta in the accent, the rest, free) with a legend, Cripta's figure in bold; it opens
  Spazio e pulizia (space by kind, the heaviest files to delete, cache and trash).
- **Buttons** (`ui/components/Buttons.kt`, the only buttons screens use): pills; the page's one
  filled button 56dp tall, tonal and destructive ones 48dp.
- **Start carousel** (Home with an empty vault): three pages to swipe, one step each (add,
  organise, lock): a tonal disc with the step's icon in the accent, a `headlineSmall` title, one
  or two lines of why, then the step's own buttons, so each page works without the others. Under
  it "Indietro", dots and "Avanti" in fixed slots; the current dot is a wider accent pill. Pages
  move with the 320 ms ease-out.
- **Long titles** in the top bar (a folder's name) glide sideways (`basicMarquee`), cut when
  animations are off.
- **"+"**: adds things. Its actions (Importa, Cartella, Nota) open in one tonal pill to the left
  of the button, each a round accent icon with its name under it. "Apri a caso" opens rather than
  adds, so it is its own small button above the "+".
- **Tag colours off** (Settings › Etichette): `TagPill` itself switches every tag to the accent's
  quiet tones (`tagOffTones`: the pill on `#1E2A3D` dark / `#D6E4FF` light, the accent as text,
  moved towards ink where it would read below 4.5:1), and cover marks take the blue preset, so no
  screen can show tag colours the user turned off.
- **Etichette** (Impostazioni): the live cover preview pinned on top, then "Libreria etichette":
  the search field (a pill, "Cerca etichetta") always above the list, then each tag as a plain
  56dp row (`TagLibraryList`): the pill as it looks everywhere, the pin icon when pinned, how many
  files it is on (tabular figures, grouped: "1.204"), the ⋮ (Modifica / Elimina, the delete in the
  error colour) and, in the custom order, the drag handle; a tap edits it; "Mostra tutte" grows the
  list in place; "Aggiungi etichetta" stays a full-width tonal button. With the custom order a tag
  moves by dragging, like files in the grid: the handle at the row's end drags at once, a long
  press on the row too; the row lifts onto the tonal tier, the others slide out of its way
  (220 ms), a tick of haptics marks each new place, and on release it settles into its slot;
  TalkBack has "Su" / "Giù" on the row. "Ordine della libreria" right under it (Alfabetico, Più
  usate, Personalizzato; "Più usate" puts the tags on most files first, ties by name), then Sulle
  copertine ("Mostra le etichette", then "Aspetto delle etichette", "Dimensione delle etichette"
  Piccola / Media / Grande and "Righe di etichette" Auto / 1 / 2 / 3, each shown at once in the
  preview), Colori, Assegnazione rapida and, last, "Manutenzione": "Unisci due etichette" (a
  tonal button; its dialog asks which tag goes, then which takes its files, and says what will
  happen before "Unisci") and, when some tag is on no file at all (the trash included), their
  names and a `DestructiveButton` "Elimina le non usate (N)" that asks first.
- **Tag editor** (`LabelEditorDialog`): under the title a small line "Su N file · M cartelle"
  (an existing tag). Then the live preview: on the left the pill assigned and not assigned
  (caption "Assegnata · non assegnata"), on the right a 112×84 cover with the mark it gets, in the
  style the covers use (`CoverMarkSample`; none, captioned "Non sulle copertine", when the tag is
  kept off them); the colour cross-fades at 120 ms. Then Nome and Sigla on one line (Nome takes
  the room, Sigla 96dp, six characters at most) with one helper line under both ("La sigla va
  sulle copertine quando non c'è un'icona.", or the name clash in the error colour). "Icona" is
  one row of six cells (`TagIconRow`): none, four that fit the name (the chosen one first) and
  "Tutte", a magnifier that opens the full picker. "Colore" (`ColorChoiceRow` with "A"), then the
  plain switch rows "Fissa in alto" and "Sulle copertine" (off: the tag stays in filters and
  details, the covers leave it out). At the bottom "Elimina" sits apart on the left in the error
  colour and asks first; Annulla / Salva on the right.
- **Personalizza cartella** (`FolderStyleDialog`): under the title "<nome> · N file". A live
  preview in two columns, the folder card as the grid draws it (`FolderMosaic`): with its files
  and empty. Then "Colore" (`ColorChoiceRow`: Altro, Nessuno, the presets) and "Icona" under accent
  headings (24dp above, 10dp under, as in the tag editor). "Icona" (`FolderIconChoices`) keeps the
  search field always in view ("Cerca tra 1.480 icone"); without a query a row "Adatte a «nome»"
  (none and five that fit) and a grid "Comuni" of twelve, six 48dp cells to a row; with one, the
  results in the same grid. A chosen icon has the accent ring and the secondary container behind
  it. Annulla / Salva as text buttons.
- **Colour choice** (`ColorChoiceRow`, the tag editor and the folder dialog): one line that
  scrolls sideways: first, always in view, "Altro" (a round rainbow; once a custom colour is
  chosen it sits inside the rainbow, ticked, and a tap opens it again), then, scrolling beside it,
  "A" automatic (or none for a folder) and the twelve presets, each swatch in its mark tone with
  the tone's own ink. The chosen swatch is told by a ring and a tick, never by colour alone.
- **Favourite folders**: the cover star (`CoverStar`) on the front picture, like on files.
- **Folder changes**: the level stays hidden until its folders and files have both loaded, then
  slides in; the previous level never flashes.
- **Fields**: `CriptaTextField`, filled with no outline or underline. Single-line fields (every
  search, links, names) are full pills; multi-line ones a 18dp slab. The fill is one tier above the
  page; inside a dialog (itself that tier) it is a darker well (`surface`, `LocalFieldContainer`),
  so a field never reads as plain text.
- **Chips**: `ChoiceChip` (neutral tonal, accent plus tick when on) and `ActionChip` (tonal);
  no outlined chips. Secondary buttons are tonal (`FilledTonalButton`), not outlined.
- **Destructive actions** (delete, empty, start over): a destructive action is still a button,
  never bare text. `DestructiveButton` is the neutral tonal button with its label and icon in the
  error colour, 48dp tall at least, full width or weighted in a row like the buttons beside it;
  never filled red, so the view keeps its one filled button. Rare actions that throw nothing away
  may stay text buttons. Dialogs (`CriptaAlertDialog`) keep the platform convention: every
  action, a confirm that deletes too, is a text button, the deleting one in the error colour; the
  dialog itself is the weight. Menu items that delete are text in the error colour.
- **Button labels** (`ButtonText`, in every button, never a bare `Text`): up to two lines, broken
  only between words, so a long translation stays readable; a word is never split. When one word
  has no room whole (large font, a narrow button beside another), the label keeps to one line as
  `OneLineText` does: down to 80 % of its size, then cut with "…" ("Riprov" + "a" was the bug).
  A label that would often be cut gets shorter words ("Inizio qui (1:23)"),
  and several buttons that may not fit side by side go in a `FlowRow`. Two lines only where the
  control is built for them (the details sheet's icon actions), and then balanced.
- **Details panel** (viewer): the file (preview, name, type and date, its actions), its figures
  as one quiet strip like Home's summary (`DetailFigure`, equal columns: the value in `titleLarge`, its
  unit smaller and quieter, then a small icon and what it is; a video's resolution by its name,
  "Full HD", a photo's in megapixels, the exact pixels under it; two balanced lines at most, never cut), the link
  as a single-line field (paste or copy at its end, saved on Done), then Persone, Etichette,
  Intro e finale, Informazioni. Each section opens with `PanelHeading` (accent heading, optional
  line of help, optional action at its end) and 24dp more above it than under it. One main action
  per section, tonal; the rare ones in a ⋮ menu. Etichette shows the file's, pinned and recent
  tags, the whole library behind "Mostra tutte" (remembered for every media until "Mostra meno"). Labels of values in sentence case ("Tipo",
  "Link"), never all capitals.
  - Persone: a face row is the face, who it is and its moments. A suggestion reads "Forse è …?"
    with ✓ / ✗ on the row; a placed face has a plain 48dp star; not them, Dividi, Elimina and
    "Non è un volto" are in the row's ⋮. "Chi è?" is only the people (search, "Nuova persona" as
    a row like the others) and the name. People given the media by hand are rows with "Togli".
  - Intro e finale: both the accent, the outro lighter. With none found, one line and "Intro da
    qui" / "Finale da qui". A found one shows "Prova" and "Regola" (the ±1 s / ±0,1 s trim opens
    only then); marking it again is in ⋮. Plain words: trovata, segnata da te, sigla.
- **Viewer filmstrip**: covers 26–54dp tall by size step, 10dp apart, 8dp corners (or round);
  the current one larger, full opacity and ringed.
- **Dialogs**: `CriptaAlertDialog` titles in `titleLarge`, shape from the theme (sheet, 28dp).
- **Backup** (Impostazioni › Backup): a one-feature page. `PageIntro` first: what the archive is,
  "Ultimo backup …" (relative time, then date, files and size; "Nessun backup ancora" before the
  first; kept per device, never restored), "Prossimo backup" (the live estimate as a `CountRow`)
  and the one filled button "Crea backup" with the free space it needs under it; while it runs the
  button gives way to a `CountRow` with the percentage and bar, then the time left. Then "Cosa
  includere" (the remembered choice; the hint says the trash never goes in): one switch per group,
  each with its icon and a one-line caption (File; Cartelle, a row opening a sheet; Copertine
  scelte a mano; Etichette e filtri salvati; Persone e volti; Analisi; Impostazioni). The folders
  sheet lists the top-level folders and the loose files with their files and size, a tap puts one
  in or out (accent bold name and a tick), "Tutte" / "Nessuna" chips, the total chosen at the end.
  Then "Opzioni" ("Comprimi i documenti") and last "Ripristino" (what a restore does, a tonal
  button). The passphrase dialog shows a bar filling up to the minimum length.
- **Downloader**: link field first (paste inside it), the analysed video as a 16:9 cover with title,
  quality as a grid of three options per row with the size under each, destination as two plain rows
  opening sheets, one wide button; the queue grouped under In corso / In attesa / Non riusciti /
  Finiti. Failed links stay, across restarts too (their record is kept marked failed and comes back
  as failed at the next unlock, never downloaded on its own), until retried or removed one by one:
  "Cancella" by Finiti takes only done and cancelled links, "Riprova tutti" sits by Non riusciti
  with two or more, and a link queued again replaces its failed entry. Each entry
  named by its video's title, else by the part of its link the other links of its site do not share,
  then the site ("first-title · site.com"; `queueLabel`), never the link cut at its end. When
  the analysis fails, under the field: why, one line in `error` with its icon ("Il downloader non
  legge questo link · …"), then a full-width tonal button "Cerca il video nella pagina" and a
  caption on what it does; the size line stays quiet. The button pushes a page over Download
  (`PageVideoFinder`: page motion, back arrow in Download's own top bar, `PageTitle` "Cerca il
  video" with the site under it, lock or globe first, and one stop/reload button at its end as in
  a browser: the cross while the page loads, reload once it has or was stopped). A link that
  failed in the queue keeps only its remove cross at the row's end; under the row, where its text
  starts, a tonal "Cerca nella pagina" and a text "Riprova" (the same short expand as the
  progress bar), since a link sent before its analysis ended never shows the first. The web page
  fills the page, laid out as a phone browser does (a page without a mobile viewport shrunk to the
  screen, never scrolling sideways; pinch to zoom); a 4dp bar over its top edge shows it loading
  without moving it. Under it a strip (`surfaceContainer`, 28dp top corners):
  "Nessun video ancora" with the hint until a stream shows up, then the count in the round mark,
  "Video trovati nella pagina", the likely one under it once read and a tonal "Scegli"; the
  strip opens the streams in the app's own `CriptaSheet` (as the folder and tag pickers), so the
  page stays free to start the video until then. The sheet: "Video trovati nella pagina" with the
  count as a plain figure at its end, then the streams as queue-like rows: round mark with the kind (HLS, DASH, MP4), the line "42:10 · 1080p
  · ≈ 1,8 GB" (length, picture, estimated size of the best quality), under it the site and the
  file, "Forse è questo" in `primary` before them on the longest stream read; "Durata e peso non
  leggibili" (muted, the mark too) when it cannot be read, the row still tappable. A caption
  ends the list: the "≈" is an estimate, the video goes back to Download, and how long the
  sites' data stays (the sentence of the setting). Cookies, cache and site storage are kept as
  Impostazioni › Import e conversione › "Dati della ricerca nella pagina" says (`BrowserKeep`,
  `BrowserData`): when the page closes, when the app closes (default; a killed process counts, checked
  at the next start), or 1 hour / 1 day / 7 days after the last page closed; "Cancella ora" wipes them. In landscape the page takes the left at full height and the streams are listed
  in a 360dp panel on its right (28dp corners on its left side, its rows filling its height), as Download keeps its queue on the right. The streams are read one at a time and only while their row is on screen,
  each reading being a yt-dlp process. The page presents itself as a browser, not an Android
  WebView, which many players refuse to start in, and opens no other window: a popup (an
  advertisement hooked on the player's first tap) is refused instead of taking the page's place.
  Advertisements are blocked as a browser's blocker does, by EasyList's network rules (fetched
  from easylist.to, kept 4 days in the cache): a player told to show one it cannot load waits on
  it and never asks for the video, and an advertisement's video is not listed. The
  folder row shows the full path from "Radice". Its sheet: the chosen path in the accent at the
  top ("Ora: Radice › …"), then one level at a time, like a file manager: a path of text buttons
  to go back, "Salva nella Radice" / "Salva in …" for the level on screen, each folder a row that
  picks it (accent name, bold, tick when chosen) with an arrow that opens it, "Nuova cartella
  qui" last (the new folder is chosen at once). The sheet keeps one height (560dp, less on a short
  screen) whatever the level holds; the level slides in as a page (320 ms along X, ease-out), keyed
  by its folder, so its rows are there when it arrives.
- **Spazio e pulizia** (Impostazioni › I tuoi dati): "Spazio occupato" first: the phone bar (see
  Home), then what Cripta holds by kind as `CountRow`s, largest first, empty kinds left out (Foto,
  Video, Note, PDF, Altri file, Cestino, Miniature e cache, Indici e database, App), then "Pulisci il
  vault" (filled), "Svuota la cache" and "Svuota il cestino" (tonal). Pulisci opens a full-screen
  list, heaviest first (chips: Peso, Nome, Data); a tap selects (cover ring and tick), the bottom
  bar says "Elimina (2,4 GB)"; the confirmation says where the files go: to the trash for N days
  when it is on, else gone for good with the space freed.

## Floating layer

Everything that floats over the content sits on one 16dp step: from the sides of the screen, from its
bottom edge (plus the system buttons with 3-button navigation; none with gestures), and between the
floating pieces. One opaque tonal fill, one soft shadow (`Modifier.floatingShadow`, 10dp), no border,
no blur, no glass, no transparency. The lists below it end with `LocalFloatingBar.current.listPadding`
(bar height + 16 + the gap, 92dp with gestures), plus `FloatingBar.FabClearance` (72dp) where the "+" floats.

- **Navigation bar** (`ui/FloatingNavBar.kt`, portrait; landscape keeps the `NavigationRail`): a capsule
  60dp tall, 16dp from the sides and the bottom, 3dp inside, tabs of equal width, a 24dp icon over a 12sp
  name, on `surfaceContainer`. The current tab has a pill in `accentTint`, its icon and name in the
  pill's "on" colour at weight 700; the others are muted at 600. A name is a `LabelText`: one line,
  down to 85%, never split. Content scrolls under the bar; scrolling never hides it.
- **Gesture**: a tap selects at once. Press and slide: the pill follows the finger (the leading edge moves
  first, the trailing one follows, two springs with no overshoot, never past the first or last tab); the
  tab opens on release, with one `onSelect`. Leaving the bar upwards or a system cancel brings the pill
  back to the current tab without a call. A tick on each tab crossed and on release. The pill darkens a
  little while pressed; the names are never dimmed (contrast stays at least 4.5:1). Keyboard and TalkBack
  activate at once. With animations off the pill snaps.
- **Accessibility**: each tab is `Role.Tab` with `selected`; the bar is named "Sezioni" and read after the
  content; targets are at least 48dp; a keyboard focus ring (2dp, accent) sits inside the capsule.
- **Large text** (font scale 1.6 or more): the bar is 72dp; only the open tab shows its name (16dp tall
  on screen, the tab takes 2.4 shares), the others are icons with a description for TalkBack. A top
  bar's title has two lines, between words, on a size that grows at most 1.3 times, never a letter and
  an ellipsis.
- **Selection toolbar**: a capsule of the same size, 16dp from the sides and the bottom, one tier up
  (`surfaceContainerHigh`); it takes the navigation bar's place (the bar slides 28dp down and fades,
  the toolbar rises, 220ms ease-out; instant with animations off). The "+" is hidden while selecting.
  The close and select-all buttons stay in the top bar.
- **Notices** (`CriptaSnackbarHost`): full width minus 16dp a side, as tall as the text, 16dp above the
  bar (the selection toolbar's place is the same). A screen with floating buttons lifts them by the
  notice's height: the vault's "+" and "a caso" buttons stay 16dp above the notice, between it and the
  buttons' own 16dp over the bar. The "+" opens its pill of actions (Importa / Cartella / Nota) above itself.
- Compact controls that float (the 44dp "a caso" button, 40dp chips) keep
  `Modifier.minimumInteractiveComponentSize()`: the touch target stays 48dp.
- The idea of the sliding pill follows the behaviour of HyperOS and of Miuix (Apache-2.0, a reference
  only; the code is Cripta's); the look is Cripta's: opaque, tonal, no glass.

## Touch and motion

- Targets at least 48dp (chips in the viewer bar at least 36dp tall with padding around them).
  Buttons: a page's main action (filled) 56dp tall, the others (tonal, destructive) 48dp; buttons
  side by side share one height. The trash keeps its actions in a bottom bar at 56dp ("Svuota il
  cestino", or Elimina / Ripristina for a selection).
- Selected state is never told by colour alone: a tick or a ring goes with it.
- A picked face looks the same everywhere (filters, people grid, groups, details, pickers): a 3dp
  accent ring (`FaceAvatar(selected = …)`), the name under it in the accent where there is one.
- Motion explains a state change and is short (120 / 220 / 320 ms, ease-out, no bounce); it
  collapses when the system removes animations. Shared pieces in `ui/theme/Motion.kt`: `popOn`
  (a toggle turning on grows from 0.7: favourite stars, a tag's tick), `popIn` (something arriving
  on a screen already up: a tag just assigned to a cover), `shakeOn` (a refused PIN or password),
  `riseIn` (an empty state's first appearance); `RollingCountText` rolls a count up or down in
  selection titles; Home's figures run to a new value; the tab glyph and the light / dark switch
  cross-fade. Nothing animates on first composition or on scroll, only on a change seen live.
- Loading: a screen that would show up empty and then jump shows `Skeleton` blocks of the size
  and shape of what replaces them (covers, rows, round faces, the figures of the Home strip), on
  the surface-container tier, no border; they breathe slowly and stand still with animations off.
  The content replaces them in place, with the "loaded" flag the screen already has. Favourites
  and the folder-cover sheet follow it too, as do the figures and results button in Intro and
  ending settings, and the space bar of Impostazioni and Spazio e pulizia
  (`DeviceSpaceBarSkeleton`: label and figure, the bar, three legend entries, at the text's real
  line heights); a spinner is left only where the shape is unknown
  (viewer, note editor).
- Navigation: tabs cross-fade with a slight drift towards the tab chosen; pages (people, a
  profile, favourites, a note, a Settings page) slide in along X from the right and Back reverses
  it; only the player moves in depth (comes forward, the page recedes).

## Copy

Plain Italian, short. Controls name their effect, not the mechanism ("Schermo diviso con i
dettagli", "Crea backup"). Messages that point to a setting use its real path
(`Impostazioni › <pagina>`).

Texts live in `res/values` (English) and in eleven translations: `res/values-ar`, `-de`, `-es`,
`-fr`, `-hi`, `-it`, `-ja`, `-ko`, `-pt-rBR`, `-ru` and `-zh-rCN`, the same list as
`xml/locales_config.xml`. A new text goes into all twelve files, at the same place. A text meant
to be joined to others with a space at its start or end (" di ", "Cartelle · ") is quoted in
every file: Android trims unquoted texts, and "18 GB di 64 GB" read "18 GBdi64 GB". A text with
a count is a `<plurals>` (read with `plural()`), with the categories of each language: one/other
in English, German and Hindi; one/many/other in Italian, Spanish, French and Portuguese;
one/few/many/other in Russian; all six in Arabic; only other in Japanese, Korean and Chinese. In
French, Portuguese, Hindi and Russian "one" also covers counts other than 1 (0, 21...), so it
writes the count, not "1". `StringsParityTest` checks that every language has the same keys in
the same order, the same placeholders and escapes, the plural categories above, and the same
edge spaces.
