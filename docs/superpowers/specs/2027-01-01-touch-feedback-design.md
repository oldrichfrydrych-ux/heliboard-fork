# E2 až E5 · Světlo, natažení, vibrace a tvar Enteru, návrh

Datum: 1. 1. 2027 · stav: **schváleno Oldou 1. 1. 2027** · zadání: `2027-01-01-expressive-elements-assignment.md`, kapitoly 6 až 9

Světlo, natažení a tvary Enteru jdou vyzkoušet ve stejné ukázce jako motivy. Vibrace ne. Každá fáze zůstává vlastní
větví a vlastním pull requestem. Technické pasti ze zadání platí a tady se neopakují.

## E2 · Světlo pod prstem

- Kruhový přechod uvnitř klávesy se středem v místě dotyku, poloměr 1,15 výšky klávesy, oříznutý jejím tvarem.
- Barva je stopa tahu motivu, na Enteru barva jeho ikony. Zadání mluvilo o světlejším nebo tmavším tónu klávesy;
  barva stopy je výraznější a drží motiv u jednoho přízvuku.
- Token `lightStrength` ve `feedback`, 0 až 1, `null` = vypnuto. Strop se počítá z barev motivu tak, aby písmeno
  zůstalo nad 4,5 : 1; vyšší hodnota se při kreslení sníží.
- Rozsvícení `EFFECTS_FAST`, zhasnutí `EFFECTS_DEFAULT`. Světlo prst nenásleduje.
- První klávesa tahu se na okamžik rozsvítí a po rozpoznání tahu zhasne (U2).
- **Bublina s písmenem.** Je ve výchozím stavu zapnutá, hranatá a zakrývá celou stisknutou klávesu, takže by zakulacení
  ani světlo nebylo vidět. V motivech se zaobleným stylem je to pilulka, která končí nad klávesou. Jinde beze změny.

## E3 · Natažení mezerníku a mazání

- Natažení = `strop × (1 − e^(−dráha / (3 × strop)))`, strop 6 % šířky klávesy. Opačná hrana stojí.
- Jen pozadí, popisek se nehýbe. Jen když vodorovný tah posouvá kurzor (U3), a tah po mazání.
- Návrat `SPATIAL_FAST`. Začátek až prvním krokem tahu.

## E4 · Rozlišené vibrace

Jeden přepínač vedle stávajících vibrací (R2). Dostupnost konstant ověřena v `api-versions.xml` z Android SDK.

| Role | Konstanta | Od verze API | Starší Android |
|---|---|---|---|
| Písmeno, mezerník | `KEYBOARD_TAP` | 8 | stejně |
| Enter | `CONFIRM` | 30 | `KEYBOARD_TAP` |
| Mazání | `CLOCK_TICK` | 21 | stejně |
| Shift, symboly | `VIRTUAL_KEY` | 5 | stejně |
| Začátek tahu | `GESTURE_START` | 30 | bez vibrace |
| Konec tahu se zapsaným slovem | `GESTURE_END` | 30 | bez vibrace |

Zadání říká „kdy se vibruje, se nemění“ a zároveň chce vibraci na začátku a konci tahu. Návrh: nové jsou jen tyhle dvě
a jen se zapnutým přepínačem. Jak se konstanty na telefonu liší, ukáže až zkouška; když Enter od písmene poslepu
rozeznat nepůjde, mapování se změní.

**Změna 2. 1. 2027, po auditu haptiky.** Přepínač vypnutý už neznamená přesně dřívější chování, protože se opravily
vibrace společné pro celou klávesnici. Obojí vede přes jedno místo, `AudioAndHapticFeedbackManager.performConstant`:

- Opakování při držení je `CLOCK_TICK` u každé klávesy i tlačítka lišty, nejvýš desetkrát za sekundu a bez zvuku.
  Role se proto určuje jen u stisku.
- Dlouhý stisk je vždy `LONG_PRESS`, i když si člověk nastavil vlastní délku stisku. Délka 0 mlčí i tady.
- Vypnutá odezva na dotyk v telefonu platí i pro klávesnici. Vypnutá odezva jednotlivého pohledu ne, ta jen brání
  tomu, aby Android přidal vlastní.
- Vlastní délka se Androidu hlásí jako odezva na dotyk (`haptics/TimedVibration.kt`).
- Nerušit se pozná i bez změny režimu zvonění, připnutí položky schránky a změna jazyka tahem po mezerníku jsou cítit
  a touchpad zavibruje ve chvíli, kdy se ukáže.

## E5 · Tvar Enteru

| Akce | Tvar |
|---|---|
| Nový řádek | zaoblení motivu |
| Další, předchozí, hotovo | pilulka |
| Hledat, přejít | kruh |
| Odeslat | zoubkovaný kruh, devět zoubků |

- Platí pro všechny motivy, i stávající (U4). Barvy a tokeny se nemění.
- Tvar se řídí tím, co Enter skutečně udělá, ne ikonou. Neurčená akce (`IME_ACTION_UNSPECIFIED`) má pilulku.
- Když má Enter místo ikony slovo, dostane pilulku, do kruhu by se nevešlo. Při psaní klávesnicí do jejího vlastního
  hledání je to akce, tedy také pilulka.
- Zoubky sahají nejvýš k okraji klávesy, kruh je proto o 7,5 % menší než u hledání (ukázka měla 5 %).
- Shift ve víceřádkovém poli tvar nemění, jinak by Enter při psaní poskakoval.
- Proměna `SPATIAL_DEFAULT`, stav mimo `KeyMotion`. První zobrazení se neanimuje.
- **Knihovna.** R3 ji povolilo kvůli složitějším tvarům. Všechny čtyři tvary ale jde popsat poloměrem podle úhlu a
  proměnu prostým mezistavem, tak je kreslí i ukázka. Návrh: `graphics-shapes` nepřidávat.

## Pořadí

E1 sloučit, pak E6 (motivy), E2, E5, E3, E4. Motivy jsou vidět hned a na E2 nečekají: token světla se do nich doplní
v E2. Plynulost psaní se měří po E1, E2 a E3 zvlášť.

Postaveno 1. 1. 2027 na jedné větvi, po fázích v samostatných commitech; E5 a E3 v jednom, protože mění stejná místa.
