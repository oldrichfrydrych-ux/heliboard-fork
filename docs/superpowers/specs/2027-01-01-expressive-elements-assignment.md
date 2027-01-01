# Tactus: expresivní prvky a nové motivy, zadání

Vlastník: Olda · 1. ledna 2027 · stav `main`: `d8de2b07`

Vychází z Oldova zadání „Expresivní prvky pro Tactus, Iter a Lente“, části A a B. Požadavky z něj jsou tu
celé. Navíc je tu výchozí stav ověřený čtením kódu na `d8de2b07`, nalezené rozdíly a technické pasti.
Nic se nesestavovalo ani nezkoušelo na telefonu. Co je návrh a ne Oldovo rozhodnutí, je tak označené.

Cíl: přenést do klávesnice to, co dělá Expressive Clock živou pod prstem, a zachovat disciplínu, kterou
Tactus má: jen pružiny Material 3 Expressive, žádné ručně laděné časy.

## 1. Fáze

| Fáze | Co z ní Olda bude mít | Čeká na |
|---|---|---|
| E0 | Zadání v repozitáři a ověřený výchozí stav | nic |
| E1 | Klávesa pod prstem změní tvar a pružně se vrátí | E0, R1 |
| E2 | Světlo v místě dotyku | E1, R1 |
| E3 | Mezerník a mazání se při tahu natáhnou za prstem | E1 |
| E4 | Enter, mazání a tah mají vlastní vibraci | R2 |
| E5 | Enter mění tvar podle toho, co udělá | E1, R3 |
| E6 | Nové motivy v expresivním duchu (nejdřív návrh, po schválení stavba) | R4; lépe po E1 a E2 |

E4 a E6 jdou udělat kdykoli. Jedna fáze = jeden návrh, jedna větev, jeden pull request, nejlépe nová session
(„Pokračuj fází E2“). Slučuje Olda.

## 2. Rozhodnutí pro Oldu

Návrh je doporučení, ne rozhodnutí. Odpověď se zapíše sem a do návrhu dané fáze.

| Č. | Otázka | Návrh | Odpověď |
|---|---|---|---|
| R1 | Specifikace pohybu z 27. 11. drží v motivu jen `profile` a `durationMultiplier` a skupina Feedback byla 25. 11. vypuštěna. Smí přibýt nová skupina tokenů? | Ano, `feedback` v `KbTheme` se dvěma nepovinnými tokeny (změna tvaru, světlo). Nemají starou předvolbu, takže pravidlo přednosti neporuší. Přepínače popupu, vibrací a zvuku se nepřidávají, důvod z 25. 11. trvá. | **Ano, obojí** (1. 1. 2027): změna tvaru i světlo. |
| R2 | Rozlišené vibrace: vlastnost motivu, nebo jedno nastavení? | Jedno nastavení zapnuto / vypnuto vedle stávajících vibrací. Stávající přepínač vždy zapisuje hodnotu, motiv by ho nikdy nepřebil. | **Jeden přepínač** (1. 1. 2027), stejný pro všechny motivy. |
| R3 | Smí kvůli tvarům Enteru přibýt `androidx.graphics:graphics-shapes`? | V první verzi ne. Začít proměnou zaoblení, o knihovně rozhodnout podle výsledku. | **Ano, hned** (1. 1. 2027), proti návrhu: složitější tvary už v první verzi E5. |
| R4 | Kolik nových motivů a co se stávajícími dvaceti? | Tři až pět párů světlý/tmavý, stávající nemazat ani neměnit. | **Nové přidat, staré protřídit** (1. 1. 2027): 3 až 5 párů a k tomu návrh, které staré vyřadit. Bez Oldova souhlasu se nic nesmaže. |

Otázky, které vyplynuly až z kódu. Ptát se na ně až před fází, které se týkají:

| Č. | Fáze | Otázka | Návrh |
|---|---|---|---|
| U1 | E1 | Jak si Olda na telefonu přepne mezi „zhranatí“ a „zakulatí“? | Ovládání v editoru motivu, v kategorii Motion, vedle profilu. Bez něj by šel token nastavit jen souborem `.kbtheme`. |
| U2 | E2 | Tah začíná obyčejným dotykem, takže klávesa pod prvním písmenem tahu se na okamžik rozsvítí dřív, než klávesnice pozná tah. Stačí, když hned zhasne? | Ano. Čekat s rozsvícením na rozpoznání tahu by zpozdilo odezvu u každého písmene. |
| U3 | E3 | Mezerník umí při tahu i přepínat jazyk nebo touchpad. Má se natahovat i tehdy? | Ne, jen když vodorovný tah posouvá kurzor (`MOVE_CURSOR`, výchozí volba). |
| U4 | E5 | Pilulka pro akci změní Enter i ve stávajících motivech. Olda přitom v R4 souhlasil jen s protříděním starých motivů, ne se změnou jejich vzhledu. | Brát to jako chování klávesnice, ne změnu motivů: barvy a tokeny zůstanou. Když to Olda nechce, přibude token a zapne se jen v nových motivech. |

## 3. Pravidla

- `CLAUDE.md` platí celý. Když se s ním zadání rozchází, zastav se a zeptej.
- Před kódem krátký návrh do `docs/superpowers/specs/` a počkat na schválení.
- Pohyb nikdy nebrzdí vstup. Znak se zapíše při dotyku jako dnes, žádná akce nečeká na konec animace.
- Jen pružiny z `MotionSpec` a `SpringRole`. Žádné nové časy ani křivky.
- Co mění polohu, velikost nebo tvar, smí překmitnout. Barva a průhlednost nikdy.
- Pod prstem se nic nehoupe: cesta dolů je kriticky tlumená, pružný je až návrat.
- S vypnutými animacemi v Androidu nebo s profilem `none` se pružiny vůbec nevytvoří (`Motion.enabled`).
- Hodnoty se čtou až při kreslení.
- Žádná nová knihovna ani oprávnění bez dotazu. Nikdy `INTERNET`.
- Nová logika do vlastních souborů, v souborech HeliBoardu jen volání na jeden dva řádky. Než přibude nový
  háček, ověř, jestli ho neunese stávající.
- Každý prvek se zkouší na telefonu zvlášť, v sestavení `optimized`. Když psaní působí pomaleji nebo méně
  přesně, prvek se vrací, jako stuha tahu 8. 12.
- Netvrď, že něco funguje, dokud to neprošlo testem nebo na telefonu.
- Repozitář je veřejný: žádné osobní údaje, klíče ani sériová čísla.

## 4. E0 · Příprava

Uložení zadání a první kontrola proti kódu jsou hotové, výsledek je v kapitolách 5 až 10 pod „Ověřeno“ a
„Pozor“. Zbývá:

1. Namátkou ověřit, že kapitoly 5 až 10 pořád odpovídají kódu na `main`.
2. Říct Oldovi rozdíly proti jeho zadání srozumitelně a krátce.
3. Položit R1 až R4 a odpovědi zapsat do tabulky v kapitole 2.

Hotovo, když je zadání v repozitáři a Olda odpověděl aspoň na R1. Do další fáze nechoď, dokud nenapíše.

**Rozdíly proti Oldovu zadání**

- Popis výchozího stavu jinak sedí, včetně hodnot pružin.
- „Při psaní tahem se nerozsvítí nic“ a „zmáčknutí se přeskakuje při psaní tahem“ platí až od rozpoznání
  tahu. První klávesa se při dotyku zmáčkne vždy (U2).
- Tah po mazání nemaže průběžně. Během tahu označuje text, smaže ho až puštění (`onUpWithDeletePointerActive`).
- Test kontrastu ikony Enteru proti přízvuku už existuje (`ReadableKeysTest`, 3 : 1, všechny motivy).
- Komentář u `MotionTokens` v `ThemeTokens.kt` tvrdí, že tokeny nikdo nečte. Už neplatí, oprav ho v E1.

**Druhá kontrola, 1. 1. 2027** (čtením kódu na `d8de2b07`, nic se nesestavovalo). Zbytek namátkou ověřených
tvrzení seděl, opraveno nebo doplněno bylo:

- E1: u deseti motivů splývají klávesy s písmeny s pozadím, tvar je tam vidět jen po dobu stisku.
- E3: tah má ještě čtvrtý konec, opakované mazání při držení.
- E4: `PointerTracker` zná i `NO_HAPTICS`; Enter se Shiftem má jiný kód; konec tahu se hlásí i bez slova.
- E5: `getActionKeyLabel` určuje jen ikonu, ne to, co Enter udělá.
- E6: soubor `.kbtheme` nese jen šest barev z deseti.

## 5. E1 · Změna tvaru při stisku

Klávesa se dnes pod prstem jen zmenší. Má při tom i změnit zaoblení.

**Ověřeno**

- `theming/motion/KeyMotion.kt`: `press` jede na `KEY_PRESS_SCALE` 0,88 pružinou `PRESS_DOWN` (1,0 / 3800,
  neškáluje se), `release` na 1,0 pružinou `SPATIAL_FAST`. Strop `MAX_CONCURRENT` = 4.
- `KeyboardView.onDrawKey` čte `scaleOf` a `offsetYOf` a volá `canvas.scale` kolem středu. Pozadí kreslí
  `onDrawKeyBackground` ze sdíleného drawable.
- `KeyboardView.setKeyboard` volá `mKeyMotion.clear()` a pak nastaví nový `Motion`.
- `ThemeDrawables.roundedKeyBackground` staví `StateListDrawable` z `GradientDrawable`; platí jen se
  `supportsRadius` (Material a Rounded s okraji) a jen když motiv má `keyRadiusDp`.

**Jak na to (návrh)**

- Podíl proměny: `((1 − měřítko) / (1 − 0,88))`, oříznutý na 0 až 1. Poloměr je lineární mezi klidovým a
  cílovým. Čistá funkce ve vlastním souboru v `theming/motion/`, testovatelná bez Androidu.
- Drawable je společný pro všechny klávesy stejného druhu. Buď samostatná instance pro stisknuté klávesy,
  nebo poloměr po nakreslení vrátit. Zapomenuté vrácení zakulatí celou klávesnici; napiš na to test.
- Bez `keyRadiusDp` není klidový poloměr v kódu znám (je v XML: 5, 10 nebo 500 dp). Token proto platí jen
  spolu s `keyRadiusDp`. Všech dvacet dodaných motivů ho má.

**Pozor**

- U osmi minimálních motivů, High Contrast Light a AMOLED Black mají klávesy s písmeny barvu pozadí. Tvar je na
  nich vidět jen pod prstem, kdy se klávesa přebarví. Po puštění barva hned zmizí a návrat tvaru s ní. Na
  zkoušku na telefonu proto vybrat motiv s viditelnými klávesami, třeba Soft Night nebo Mint.

**Úkoly**

1. Nepřidávat druhou pružinu, podíl odvodit z měřítka v `KeyMotion`. Při překmitu návratu podíl oříznout;
   měřítko překmitnout smí.
2. Token cílového zaoblení do nové skupiny `feedback` v `KbTheme` (po R1). `null` = beze změny tvaru.
3. Skupinu přidat i do `KbThemeFile` (`Doc`, čtení i zápis). Soubor neznámé klíče tiše přeskakuje, takže by
   se token při vývozu a dovozu ztratil bez chyby. `SCHEMA` zůstává 1, jen se přidává.
4. Zachovat bílý základ, tónování násobením, pořadí stavů a chování akční klávesy podle `ThemeDrawables.kt`.
5. Styly bez `supportsRadius` beze změny. První verze jen na hlavní klávesnici, ne v panelu s diakritikou a emoji.
6. Navrhnout výchozí cílové zaoblení a připravit dvě varianty k vyzkoušení: zhranatí, zakulatí (U1).
7. Do specifikace `2026-11-27-motion-design.md` (Non-goals, „New theme tokens beyond the two“) připsat, že to
   R1 změnilo a kdy.

**Hotovo, když**

- U motivu s tokenem je změna při pomalém stisku vidět a při rychlém psaní neruší.
- Bez tokenu, s profilem `none` a s vypnutými animacemi se kreslí přesně to, co dnes.
- Test pokrývá výpočet poloměru včetně ořezu, rušení při `setKeyboard` a cestu `.kbtheme` tam a zpět.
- Plynulost při rychlém psaní na telefonu není horší. Napiš, čím jsi ji měřil.

## 6. E2 · Světlo pod prstem

**Ověřeno**

- `DrawingProxy.onPrimaryKeyPressed(Key)` dostává jen klávesu. Volá ho `PointerTracker.setPressedKeyGraphics`.
  Místo dotyku má `PointerTracker` v `mDownCoordinates` a `mLastX` / `mLastY`.
- Klávesa nemá vlastní průhlednost pozadí (omezení č. 2 ve specifikaci pohybu).
- Při rozpoznání tahu se volá `setReleasedKeyGraphics`, tam se dá světlo zhasnout.

**Pozor**

- Záznam v `KeyMotion` zmizí, když doběhne pružina měřítka. Světlo má vlastní pružinu a nesmí s ním zmizet
  ani zůstat viset.
- `onDrawKey` kreslí v souřadnicích klávesy a už zmenšený. Místo dotyku přepočti stejně, jinak bude střed vedle.
- Klávesa se překresluje i v softwarové větvi přes `mInvalidatedKeys`; `hasMotion` o světle neví.

**Úkoly**

1. Předat místo dotyku co nejmenším zásahem do `PointerTracker` a `DrawingProxy`. Nejdřív zvážit rozšíření
   stávajícího volání.
2. Uvnitř klávesy kruhový přechod se středem v místě dotyku, oříznutý tvarem klávesy (včetně tvaru z E1).
   Rozsvícení `EFFECTS_FAST`, zhasnutí `EFFECTS_DEFAULT`.
3. Barva z motivu: na tmavém světlejší tón, na světlém tmavší. Síla je token ve `feedback`, `null` = vypnuto.
   Token i do `KbThemeFile`.
4. Síla nesmí stáhnout kontrast popisku pod 4,5 : 1. Test počítá s popiskem na nejsilnějším místě světla.
5. Při psaní tahem se nekreslí (U2). Stejný strop čtyř kláves a stejné rušení jako u zmáčknutí.
6. Pohyb prstu světlo následuje jen tehdy, když to nestojí víc než překreslení té jedné klávesy.

**Hotovo, když**

- Na tmavém motivu je světlo vidět a po puštění plynule zhasne.
- Po rozpoznání tahu nesvítí nic.
- S tokenem `null` nevznikne žádný objekt navíc.
- Plynulost při rychlém psaní není horší než po E1.

## 7. E3 · Natažení mezerníku a mazání

**Ověřeno**

- `PointerTracker.onKeySwipe` řídí tah po mezerníku i mazání (`mKeySwipeAllowed`, `sInKeySwipe`,
  `mInHorizontalSwipe`, `mInVerticalSwipe`). Vibraci `GESTURE_MOVE` dává `KeyboardActionListenerImpl`.
- Klávesa nakreslená mimo svůj obdélník se ořízne. Překmit řeší `motionPad`, 2 % delší strany plus 1 px.

**Pozor**

- `mStartX` se po každém kroku posouvá (`mStartX += …`). Dráhu prstu počítej z `mDownCoordinates`, jinak se
  natažení po každém kroku vrátí k nule.
- Držená klávesa je zmenšená na 0,88, takže má na každé straně volných přesně 6 % šířky. Natažení se stropem
  6 % se tedy vejde do jejího obdélníku a sousedy nepřekryje. Přes okraj jde jen překmit při návratu.
- Natáhnout se má pozadí, ne popisek. Na mezerníku je název jazyka a zdeformovaný by rušil.
- Tah končí čtyřmi cestami: puštění, zrušení, panel dlouhého stisku a opakované mazání při držení
  (`onKeyRepeat`). Natažení musí skončit ve všech. První tři volají `setReleasedKeyGraphics`, čtvrtá ne.
  Poslední dvě přijdou jen před prvním krokem tahu, ten jejich časovače ruší. Když natažení začne až prvním
  krokem, zbývají dvě.

**Úkoly**

1. Po dobu tahu natáhnout klávesu vodorovně ve směru prstu. Opačná hrana stojí, natažení roste s dráhou a má
   měkký strop kolem 6 % šířky. Výpočet jako čistá funkce.
2. Po puštění návrat pružinou `SPATIAL_FAST` s překmitem.
3. Rozšířit překreslovanou oblast stejně jako u překmitu zmáčknutí, ve vykreslení i v mazání pozadí.
4. Jen vodorovný tah po mezerníku (U3) a tah po mazání. Písmena, svislý tah a ostatní klávesy ne.
5. Natažení nesmí změnit, kam tah míří, ani krok kurzoru.

**Hotovo, když**

- Mezerník se při posunu kurzoru natáhne za prstem a po puštění odskočí zpět.
- Posun kurzoru a mazání fungují stejně přesně jako předtím, ověřeno na telefonu.
- S profilem `none` se nic nenatahuje.

## 8. E4 · Rozlišené vibrace

**Ověřeno**

- `event/HapticEvent.kt` (soubor HeliBoardu): `KEY_PRESS` (`KEYBOARD_TAP`), `KEY_LONG_PRESS`, `KEY_REPEAT`,
  `GESTURE_MOVE` (`CLOCK_TICK`). Puštění klávesy a začátek a konec gesta jsou zakomentované.
- `PointerTracker` vybírá `KEY_PRESS` a `KEY_REPEAT`, a `NO_HAPTICS` u dlouhého stisku bez panelu.
  Kód klávesy ale jde dál až do
  `LatinIME.hapticAndAudioFeedback(code, …)`, takže roli lze určit tam bez zásahu do `PointerTracker`.
- Vlastní délka platí pro `KEY_PRESS` a `KEY_LONG_PRESS` a systémovou konstantu přebíjí.
- O vibraci rozhoduje přepínač vibrací a režim Nerušit v `AudioAndHapticFeedbackManager`. `minSdk` je 24.

**Pozor**

- `performAudioFeedback` hraje zvuk jen pro `HapticEvent.KEY_PRESS`. Kdyby Enter nebo mezerník dostaly vlastní
  hodnotu v `HapticEvent`, **přestaly by znít**. Roli proto veď vedle události, ne místo ní.
- Konec tahu se zapsaným slovem není zvednutí prstu. Slovo je známé až po dekódování
  (`onTailBatchInputResultShown`). V návrhu řekni, kde vibrace bude, a změř, jestli nepůsobí opožděně. Volá se
  i s prázdným výsledkem, kdy se nic nezapsalo; to je potřeba odlišit.
- Enter nemá jeden kód: se Shiftem ve víceřádkovém poli je to `SHIFT_ENTER`, při hledání emoji
  `INLINE_EMOJI_SEARCH_DONE`. Role musí pokrýt i ty.
- `GESTURE_START`, `GESTURE_END` a `CONFIRM` jsou až od Androidu 11 (API 30). Dostupnost každé konstanty ověř
  v dokumentaci, ne z paměti.

**Úkoly**

1. Roli vibrace určit v novém souboru: písmeno, mezerník, Enter a akce, mazání, přepínače (Shift, symboly),
   začátek tahu, konec tahu se zapsaným slovem.
2. Každé roli systémová konstanta s ověřením verze a návratem na dnešní klepnutí. Žádné vlastní délky.
3. Nastavení „Rozlišené vibrace“ (po R2). Vypnuté = přesně dnešní chování.
4. Vlastní délka dál platí pro písmeno a dlouhý stisk. Nové role ji nepoužívají, jinak by splynuly.
5. Kdy se vibruje, se nemění.
6. Texty do `strings_tactus.xml` ve `values` a `values-cs` (a regionální angličtiny, pokud se pravopis liší).

**Hotovo, když**

- Olda poslepu rozezná Enter od písmene a pozná začátek a konec tahu.
- S vypnutým nastavením se klávesnice chová stejně jako dnes, včetně zvuků.
- Test pokrývá převod klávesy na roli, návrat na starších verzích a to, že zvuk Enteru, mezerníku a mazání zůstal.

## 9. E5 · Tvar Enteru podle akce

**Ověřeno**

- Enter má vlastní pozadí (`ACTION_KEY_BACKGROUND`). Ve stylu Rounded je pilulka, s `keyRadiusDp` má poloměr
  jako ostatní klávesy.
- Ikonu Enteru určuje `KeyLabel.getActionKeyLabel` podle `imeAction`, `isMultiLine` a `internalAction`. Co Enter
  udělá, rozhoduje `InputLogic.handleNonFunctionalEvent`: nový řádek jen při `IME_ACTION_NONE`, jinak akce.
- Dlouhý stisk od 29. 12. nabízí Úkol a Událost.

**Pozor**

- Přechod mezi poli znamená nový `setKeyboard` a ten všechny pružiny `KeyMotion` ruší. Proměna Enteru musí
  mít stav mimo `KeyMotion`, jinak se tvar vždy změní skokem.
- `setKeyboard` běží i při každém Shiftu. Ve víceřádkovém poli se Shiftem Enter píše nový řádek, takže by se
  tvar měnil při každém stisku Shiftu. Rozhodni v návrhu, jestli to má být vidět, nebo ne.
- Když aplikace akci neurčí (`IME_ACTION_UNSPECIFIED`), ikona ukazuje nový řádek, ale Enter pošle akci. Tvar
  podle ikony a tvar podle skutečnosti se tu liší. V návrhu rozhodni, čím se řídit.
- První zobrazení klávesnice se neanimuje, není z čeho přecházet.
- Klidový tvar Enteru je výchozí bod pro E1, ne `keyRadiusDp`.

**Úkoly**

1. Rozlišit dva stavy: nový řádek, nebo akce (odeslat, hledat, přejít, hotovo, další). Čistá funkce s testem.
2. Nový řádek má zaoblení motivu, akce plnou pilulku, pokud pro ni návrh neurčí složitější tvar (U4).
3. Mezi poli se tvar promění pružinou `SPATIAL_DEFAULT`.
4. Nabídka dlouhého stisku, ikona ani barva se nemění.
5. Složitější tvary (třeba zoubkovaný kruh pro odeslání) už v první verzi, přes `androidx.graphics:graphics-shapes`
   (R3). V návrhu říct, která akce má který tvar, a nechat schválit. Před přidáním ověřit v dokumentaci verzi,
   nejnižší podporovaný Android a to, že knihovna nepřidá žádné oprávnění.

**Hotovo, když**

- V poli s odesláním má Enter schválený tvar akce, v poznámce s novým řádkem má tvar ostatních kláves a přechod je plynulý.
- Styly bez podpory zaoblení se nezmění.

## 10. E6 · Návrh motivů

Návrhářský úkol. Nejdřív návrh k výběru, stavba až po Oldově schválení.

**Ověřeno**

- `theming/ShippedThemes.kt` dodává dvacet motivů v deseti párech: Soft Lavender a Soft Night, Paper a Graphite,
  High Contrast Light a AMOLED Black, Mint, Caret, Depth, Cobalt, Rouge, Dot, Sky, každý s tmavou dvojicí.
- Motiv je deset barev a balík `KbTheme`: tvar, písmo, pozadí, pohyb.
- Profil pohybu výslovně nastavují jen Soft Lavender a Soft Night, ostatní padají na Expressive.
- Cobalt, Rouge, Dot a Sky jsou minimální: bez viditelných kláves, jedna plocha, Enter jediný výrazný tvar.
- `seedIfNeeded` zakládá motivy jako uživatelské a existující nepřepisuje. `resetAll` je vrátí.
- `ShippedThemesTest` drží popisek a nápovědu na 4,5 : 1 a má jména vypsaná napevno, včetně testu
  `thereAreTwentyPresetsInLightDarkPairs`. Barvu ikony Enteru volí `Readable.onAccent` podle přízvuku sama.

**Pozor**

- `.kbtheme` nese jen šest barev z deseti. Mezerník, jeho text, text návrhů a stopu tahu dovoz odvodí
  (`KbThemeFile.colorsOf`). Motiv, který má některou z nich vlastní, se vrátí jiný: dnes sedmnáct z dvaceti
  dodaných, beze změny jen Graphite, High Contrast Light a AMOLED Black. Úkol 9 tak neprojde, dokud se čtyři
  barvy nepřidají do souboru jako nepovinné.

- Vyřazení z `names` motiv z telefonu nesmaže, je tam uložený jako uživatelský. Smazat ho jen ručně nestačí:
  dokud je v `names`, `seedIfNeeded` ho při příštím otevření výběru založí znovu. Vyřazovaný motiv může být
  nastavený na den, noc nebo pro aplikaci; návrh musí říct, co se pak stane.

**Co znamená „v expresivním duchu“**

- **Jedna silná barva.** Přízvuk patří Enteru a stopě tahu. Pozadí, klávesy a funkční klávesy jsou tři tóny
  jedné plochy.
- **Tvar s názorem.** Zaoblení a mezery se volí spolu: velké zaoblení chce větší mezery. Enter je nejvýraznější tvar.
- **Pohyb jako vlastnost motivu.** Každý motiv výslovně nastaví `profile` a `durationMultiplier`. Hravý je
  Expressive, pracovní Standard.
- **Odezva pod prstem.** Když jsou hotové E1 a E2, motiv nastaví i je. Jinak je návrh uvede jako plán.
- **Písmo jako výraz.** `labelBold` a `labelScale` jsou součást charakteru.
- **Světlá i tmavá verze jsou navržené, ne převrácené.**
- **Dospělý vzhled.** Žádné duhy ani přechody přes celou klávesnici. První návrh Fortisu Olda odmítl jako dětinský.

**Směry** (názvy pracovní, konečné anglicky; jeden lze nahradit vlastním, když ho zdůvodníš)

| Směr | Charakter | Tvar a pohyb | Odezva |
|---|---|---|---|
| Oblázek | Měkká teplá neutrální plocha a jeden sytý přízvuk | Velké zaoblení, větší mezery, tučné popisky, Expressive 1,0 | Klávesa se zhranatí |
| Noc | Čistě černá pro OLED, bez viditelných kláves | Vychází z minimálních motivů, Expressive | Hlavní je světlo pod prstem, stopa tahu ve stejné barvě |
| Rodina | Barvy Oldových aplikací: Fortis, Robur, Iter a Lente | Zaoblení podle aplikace, Expressive | Podle aplikace; Fortis zmáčknutí se změnou tvaru |
| Kancelář | Klidná chladná neutrální pro pracovní aplikace | Menší zaoblení, Standard 1,0 | Bez světla, jen zmáčknutí |

Pozor na podobnost: Oblázek proti Paper a Caret, Noc proti AMOLED Black, Kancelář proti Graphite.

U Rodiny popiš, jak si Olda motiv přiřadí dané aplikaci ve stávajícím nastavení (`theming/perapp/`).
Nenastavuj to za něj.

**Barvy rodiny** (světlý / tmavý), opsané 1. 1. 2027 z Fortisu a Roburu (`ui/theme/Color.kt`) a z Iteru a Lente
(`docs/design.md` → Look). Přiřazení k rolím klávesnice je součást návrhu.

| Role v aplikaci | Fortis | Robur | Iter a Lente (Papír) |
|---|---|---|---|
| Plocha | #F3F2EF / #121316 | #FFF8F6 / #1A1216 | #FAF7F3 / #1A1714 |
| Karty | #FFFFFF / #1F2024 | #F8EAE4 / #261C21 | #FFFFFF / #24201C |
| Vyšší plocha | #E9E7E2 / #292A2F | #F1DFD8 / #32262C | linky #E2DAD0 / #3A342E |
| Text | #1A1B1F / #E4E2E6 | #221A16 / #F1DEE4 | #1F1B17 / #F4EFE9 |
| Vedlejší text | #5C5B57 / #B4B3BB | #53433B / #D6C1C8 | #6B6157 / #BDB3A8 |
| Hlavní akce | #1A1B1F / #ECE7DC | #8B4A1E / #FFB68A | přízvuk |
| Přízvuk | #B93A0C / #FF6A3D | měď #FFDBC8 / #6F3812, lilek #F3DAE8 / #553F4D | Lente #CF4522 / #E2502A, Iter tlačítko přidání #E2502A |
| Spodní lišta | plocha | vyšší plocha | #1F1B17 / #2C2722 |

Spočítaný kontrast: text a vedlejší text na kartách projde ve všech šesti případech (nejnižší 6,05 : 1, Papír
světlý). Bílá ikona by na tmavém přízvuku Fortisu měla jen 2,85 : 1 a na Roburu 1,71 : 1, tam musí být tmavá.

**Úkoly**

1. Přečíst `ShippedThemes.kt`, `ThemeTokens.kt`, `ThemeContrast.kt`, `ShippedThemesTest` a návrhy
   `2026-11-25-advanced-theming-design.md` a `2026-12-20-per-app-theme-design.md`.
2. Návrh do `docs/superpowers/specs/`: pro každý motiv název, věta charakteru, všechny barvy obou verzí, všechny
   tokeny, spočítaný kontrast popisku a nápovědy.
3. Náhledy bez instalace: obrázky ze stávajícího náhledu, pokud jdou vykreslit v testu, jinak jedna stránka HTML.
   Napsat, která cesta to je.
4. U každého motivu říct, čím se liší od stávajících dvaceti.
5. Počkat na výběr. Olda může škrtat, měnit barvy a chtít další kolo.
6. Po schválení: jména do `names`, hodnoty do `presetOf`, opravit komentář s počtem a testy, které počet hlídají.
7. Navrhnout, které stávající motivy vyřadit, u každého s důvodem (R4). Vyřadit jen ty, které Olda výslovně
   schválí, ostatní neměnit. Motiv, který si Olda upravil, se při aktualizaci nepřepíše ani nesmaže.
8. Rozšířit `ShippedThemesTest` o nové motivy. Ikonu Enteru hlídá `ReadableKeysTest`; ověřit, že nové motivy bere.
9. Ověřit vývoz a dovoz `.kbtheme` každého nového motivu beze změny.

**Hotovo, když**

- Návrh s náhledy je schválený a rozhodnutí jsou v něm zapsaná.
- Nové motivy jsou ve výběru s náhledem, jdou přiřadit dni, noci i aplikaci a projdou testem kontrastu.
- Vyřazené jsou jen motivy, které Olda schválil. Ostatní a Oldovy úpravy zůstaly, jak byly.
- Olda si na telefonu přepnul každý nový motiv ve světlé i tmavé verzi.

## 11. Co sem nepatří

Sklo, rozostření a záře kolem prvků. Přetáčení textu v liště návrhů. Natahování písmen za prstem. Nové zvuky.
Vodorovné listování mezi záložkami. Ruční křivky. Barvy z tapety Tactus z HeliBoardu už má a zůstávají.

## 12. Jak končí každá fáze

Oldovi česky a bez žargonu: co je jinak (jedna až tři věty); co je ověřené testem, co na telefonu a co vůbec;
co má vyzkoušet rukou (nejvýš pět bodů) a jak má pohyb působit; co jsi našel a neopravil; odkaz na pull request
a další krok.

## 13. Příloha: pružiny

Tlumení / tuhost, `MotionSpec.kt`. Profil `none` nevytváří žádné.

| Role | Expressive | Standard |
|---|---|---|
| `SPATIAL_FAST` | 0,6 / 800 | 0,9 / 1400 |
| `SPATIAL_DEFAULT` | 0,8 / 380 | 0,9 / 700 |
| `SPATIAL_SLOW` | 0,8 / 200 | 0,9 / 300 |
| `EFFECTS_FAST` | 1,0 / 3800 | stejné |
| `EFFECTS_DEFAULT` | 1,0 / 1600 | stejné |
| `EFFECTS_SLOW` | 1,0 / 800 | stejné |
| `PRESS_DOWN` | 1,0 / 3800, neškáluje se | stejné |
