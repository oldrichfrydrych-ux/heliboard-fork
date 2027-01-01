# E1 · Změna tvaru klávesy při stisku, návrh

Datum: 1. 1. 2027 · stav: **schváleno Oldou 1. 1. 2027, postaveno, plynulost na telefonu zatím nezměřená** · zadání: `2027-01-01-expressive-elements-assignment.md`, kapitola 5

Vychází ze čtení kódu na `d8de2b07`.

## Záměr

Klávesa se dnes pod prstem jen zmenší. Nově při tom změní i zaoblení rohů a po puštění se pružně vrátí.
Zapíná se v motivu. Bez zapnutí se kreslí přesně to, co dnes.

## Co uvidí Olda

V editoru motivu v části Pohyb přibude volba **Tvar při stisku** (U1):

| Volba | Cílové zaoblení | Jak to vypadá u motivu se zaoblením 12 dp |
|---|---|---|
| Beze změny (výchozí) | žádné | jako dnes |
| Zhranatí | 2 dp | rohy se zaostří |
| Zakulatí | 24 dp | z klávesy je pilulka; kreslení zaoblení zastaví na polovině kratší strany |

**Olda si 1. 1. 2027 vybral Zakulatí.** Výchozí stav se tím nemění, E6 z toho vyjde u nových motivů.

Dodané motivy volbu nedostanou, nastaví ji až E6. Na zkoušku si ji Olda zapne ve svém motivu.

**Omezení**

- Potřebuje styl Material nebo Zaoblený a zapnuté **okraje kláves**, stejně jako zaoblení. Výchozí stav okrajů
  je vypnuto. Bez nich je volba zašedlá se stejným vysvětlením, jaké má zaoblení.
- Vestavěné motivy HeliBoardu se v editoru upravit nedají, takže se jich to netýká.
- U motivů, kde mají klávesy barvu pozadí, je tvar vidět jen pod prstem (zadání, kapitola 5, „Pozor“).
- Písmeno zakrývá prst a bublina. Nejvíc je změna vidět na mezerníku, Enteru a při návratu.

## Jak to funguje

1. **Výpočet.** Podíl proměny = `(1 − měřítko) / (1 − 0,88)`, oříznutý na 0 až 1. Poloměr je lineární mezi
   klidovým a cílovým, oba nejdřív oříznuté na polovinu kratší strany klávesy, jinak by se část cesty neprojevila.
   Žádná druhá pružina. Při překmitu návratu je podíl 0, takže tvar zůstane klidový a překmitne jen velikost.
2. **Token.** `FeedbackTokens(pressedRadiusDp: Float? = null)` jako skupina `feedback` v `KbTheme`. Druhý token,
   světlo, přidá E2.
3. **Soubor motivu.** `KbThemeFile` dostane skupinu `feedback` ve čtení, zápisu i v `hasPayload`. Hodnota mimo
   0 až 64 dp se bere jako nenastavená. `SCHEMA` zůstává 1.
4. **Kreslení.** Klávesa v pohybu se kreslí z vlastní sady čtyř pozadí (písmena, funkční, Enter, mezerník),
   obarvené stejnou cestou jako klidová. Poloměr se nastaví těsně před nakreslením. Klidových pozadí se nikdo
   nedotkne, takže zapomenuté vrácení poloměru nemůže zakulatit celou klávesnici.
5. **Kdy sada vznikne.** Při prvním stisku, jen na hlavní klávesnici a jen když motiv má `keyRadiusDp` i
   `pressedRadiusDp` a styl zaoblení umí. Jinak se nevytvoří nic.

**Soubory**

| Soubor | Změna |
|---|---|
| `theming/motion/KeyShape.kt` (nový) | výpočet poloměru jako čistá funkce a sada pozadí pro klávesu v pohybu |
| `theming/ThemeTokens.kt` | skupina `feedback`; oprava komentáře u `MotionTokens`, který už neplatí |
| `theming/KbThemeFile.kt` | skupina `feedback` |
| `theming/settings/ThemeEditorScreen.kt` | volba Tvar při stisku |
| `strings_tactus.xml`, `values` a `values-cs` | texty volby |
| `keyboard/KeyboardView.java` (HeliBoard) | jedno pole a výběr pozadí v `onDrawKey` |
| `2026-11-27-motion-design.md` | poznámka, že pravidlo „jen dva tokeny“ změnilo rozhodnutí R1 z 1. 1. 2027 |

## Zvažované cesty

- **Vlastní sada pozadí pro klávesy v pohybu (zvoleno).** Pár objektů navíc, zato klidové klávesy nejde pokazit.
- **Společné pozadí a po nakreslení vrátit poloměr.** Bez objektů navíc, ale jedno zapomenuté vrácení zakulatí
  celou klávesnici.
- **Kreslit tvar přímo na plátno.** Obešlo by barvení a stavy, které dnes řeší pozadí, a musely by se napsat znovu.

## Mimo rozsah

Panel s diakritikou, emoji, tvar Enteru podle akce (E5), světlo (E2), změna dodaných motivů (E6).

## Ověření

**Testem**

- poloměr na začátku, uprostřed, na konci a při překmitu; ořez na polovinu kratší strany
- klidové pozadí má po stisku stejný poloměr jako před ním
- bez tokenu, bez `keyRadiusDp` a u stylu bez podpory nevznikne nic
- `setKeyboard` uprostřed stisku vrátí klidový tvar
- `.kbtheme` tam a zpět s tokenem i bez něj
- celá sada testů

**Na telefonu,** v sestavení `optimized`, až po Oldově souhlasu s instalací

- Olda zkusí zhranatí i zakulatí, pomalu a při rychlém psaní, a vypnuté animace v Androidu.
- Plynulost: `dumpsys gfxinfo`, stejný text a stejná aplikace s volbou vypnutou a zapnutou, střídavě víckrát.
  Porovná se podíl opožděných snímků. Když bude psaní působit pomaleji, prvek se vrací.

## Návaznost

Větev `feat/key-shape-press` vychází z větve se zadáním. Stejná místa v `KbThemeFile.kt` mění pull request 86
(barvy v souboru motivu), proto je nejlepší sloučit ho před stavbou E1.
