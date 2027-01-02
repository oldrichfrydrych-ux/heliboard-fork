# E6 · Nové motivy, návrh

Datum: 1. 1. 2027 · stav: **schváleno Oldou 1. 1. 2027 s jednou změnou** · zadání: `2027-01-01-expressive-elements-assignment.md`, kapitola 10

Oldova změna: „Jsou hezké, jen všechny se musí zakulaťovat a musí být v rounded designu.“ Všechny motivy proto mají
zřetelně zaoblené klávesy, které se pod prstem zakulatí na pilulku. Staví se doporučených pět, Vermilion ne.

Náhled: hratelná stránka HTML mimo repozitář, ne snímky z aplikace. Písmo, mezery a barva stisknuté klávesy jsou
v ní přiblížené; skutečný vzhled ukáže až sestavení. Kontrast je spočítaný z barev níže, v aplikaci neověřený.

## Co se navrhuje

Šest párů světlý a tmavý. R4 dovoluje tři až pět, doporučení je prvních pět.

- **Pebble** (Oblázek). Teplý kámen a jediná sytá barva, švestková. Nejblíž má k motivům Paper a Caret. Ty jsou béžové s karamelovým nebo jantarovým Enterem a hranatější. Pebble je šedší, klávesy jsou oblejší a popisky tučné.
- **Firefly** (Noc). V noci čistě černá a světlo jen pod prstem. Ve dne se barvy prohodí. Nejblíž má k motivům AMOLED Black a Dot. AMOLED Black má fialový přízvuk a žádnou odezvu, Dot je šedý s oranžovým Enterem. Limetkovou nemá žádný stávající motiv.
- **Forge** (Rodina: Fortis). Inkoust a popel. Oheň se ukáže, až když píšete. Nejblíž má k motivům Dot a Graphite. Dot má oranžový Enter pořád na očích a nemá klávesy. Tady je Enter inkoustový a oranžová je jen ve stopě tahu a ve světle pod prstem.
- **Copper** (Rodina: Robur). Měď na pudrové ploše a lilkový mezerník. Nejblíž má k motivům Rouge a Paper. Rouge má vínová písmena a neviditelné klávesy. Copper má klávesy vidět a nese dvě barvy: měď na Enteru, lilek na mezerníku.
- **Ledger** (Kancelář). Chladný a klidný. Klávesa se zakulatí, ale nesvítí. Nejblíž má k motivu Graphite. Ten je čistě šedý a světlou dvojici má béžovou. Ledger je modrošedý v obou verzích, s petrolejovým Enterem a strohým pohybem.
- **Vermilion** (Rodina: Iter a Lente). Papír na papíru a rumělkový Enter. Nejblíž má k motivům Dot a Caret. Nejméně nový z celé šestice: neutrální plochu s oranžovým Enterem už má Dot. Smysl má hlavně jako dvojče Iteru a Lente.

## Tokeny

Světlo je síla pro světlou / tmavou verzi, osm desetin nejvyšší čitelné hodnoty. Potřebuje token z E2.

| Motiv | Směr | Zaoblení dp | Mezery | Tučně | Velikost písma | Pohyb | Zaoblení při stisku dp | Světlo |
|---|---|---|---|---|---|---|---|---|
| Pebble | Oblázek | 14 | 1,20 | ano | – | expressive 1,0 | 24 | 0,23 / 0,19 |
| Firefly | Noc | 14 | 1,00 | – | 1,06 | expressive 1,0 | 24 | 0,26 / 0,22 |
| Forge | Rodina: Fortis | 13 | 1,05 | ano | – | expressive 1,0 | 24 | 0,26 / 0,34 |
| Copper | Rodina: Robur | 14 | 1,15 | – | – | expressive 1,0 | 24 | 0,26 / 0,11 |
| Ledger | Kancelář | 13 | 1,00 | – | – | standard 1,0 | 24 | – |
| Vermilion | Rodina: Iter a Lente | 13 | 1,10 | – | – | expressive 1,0 | 24 | 0,26 / 0,39 |

Víc než 14 dp v klidu nemá žádný: písmeno je pilulka už kolem 17 dp a zakulacení při stisku by pak nebylo vidět.

**Zaoblený styl nese motiv.** Zaoblení funguje jen ve stylu Rounded nebo Material s ohraničenými klávesami. Ohraničení
je přitom ve výchozím nastavení vypnuté a motiv by pak byl bez kláves. Nové motivy proto mají token
`shape.roundedStyle` a kreslí se ve stylu Rounded s ohraničením, ať je v nastavení cokoli. Nastavení se nepřepisuje:
po přepnutí na jiný motiv platí zase ono. Sada ikon zůstává podle nastavení.

## Barvy

| Motiv | Pozadí | Klávesy | Funkční | Písmena | Nápověda | Enter | Stopa | Mezerník | Text mezerníku |
|---|---|---|---|---|---|---|---|---|---|
| Pebble | #D9D3CD | #F3EFEB | #C7BFB7 | #2A2325 | #665B5A | #8E2A7E | #8E2A7E | #F3EFEB | #2A2325 |
| Pebble Dark | #191617 | #322C2D | #241F20 | #F0E9E6 | #B3A7A4 | #E58AD3 | #E58AD3 | #322C2D | #F0E9E6 |
| Firefly | #DFEAA8 | #DFEAA8 | #DFEAA8 | #1C2006 | #4F5722 | #1C2006 | #5E7000 | #CBD98A | #1C2006 |
| Firefly Dark | #000000 | #000000 | #000000 | #F2F4E6 | #9DA38A | #D4F04F | #D4F04F | #1A1D10 | #F2F4E6 |
| Forge | #E9E7E2 | #FFFFFF | #DAD7D0 | #1A1B1F | #5C5B57 | #1A1B1F | #B93A0C | #FFFFFF | #1A1B1F |
| Forge Dark | #121316 | #292A2F | #1F2024 | #E4E2E6 | #B4B3BB | #ECE7DC | #FF6A3D | #292A2F | #E4E2E6 |
| Copper | #F1DFD8 | #FFF8F6 | #E4CBC0 | #221A16 | #53433B | #8B4A1E | #8B4A1E | #F3DAE8 | #221A16 |
| Copper Dark | #1A1216 | #32262C | #261C21 | #F1DEE4 | #D6C1C8 | #FFB68A | #FFB68A | #553F4D | #F1DEE4 |
| Ledger | #DDE3E8 | #FFFFFF | #CBD4DB | #17212B | #52616E | #1F5A6E | #1F5A6E | #FFFFFF | #52616E |
| Ledger Dark | #10161B | #222C34 | #182027 | #DDE5EB | #98A8B4 | #7FB6C9 | #7FB6C9 | #222C34 | #98A8B4 |
| Vermilion | #FAF7F3 | #FFFFFF | #E2DAD0 | #1F1B17 | #6B6157 | #CF4522 | #CF4522 | #E2DAD0 | #1F1B17 |
| Vermilion Dark | #1A1714 | #2C2722 | #24201C | #F4EFE9 | #BDB3A8 | #E2502A | #E2502A | #3A342E | #F4EFE9 |

Desátá barva, text návrhů, je u všech stejná jako písmena.

## Kontrast

Meze: písmena, nápověda a text mezerníku 4,5 : 1, Enter na pozadí a ikona Enteru 3 : 1. Poslední sloupec je nejvyšší
síla světla, při které písmeno v nejjasnějším místě zůstane nad 4,5 : 1 a nápověda nad 3 : 1, a výsledný kontrast písmene.

| Motiv | Písmena | Nápověda | Mezerník | Enter na pozadí | Ikona Enteru | Strop světla → kontrast |
|---|---|---|---|---|---|---|
| Pebble | 13,44 | 5,72 | 13,44 | 5,09 | 7,55 | 0,29 → 7,17 |
| Pebble Dark | 11,41 | 5,85 | 11,41 | 7,62 | 4,13 | 0,24 → 5,87 |
| Firefly | 13,09 | 6,06 | 10,99 | 13,09 | 16,69 | 0,33 → 7,46 |
| Firefly Dark | 18,86 | 8,04 | 15,37 | 16,38 | 7,60 | 0,28 → 7,22 |
| Forge | 17,21 | 6,80 | 17,21 | 13,92 | 17,21 | 0,33 → 8,65 |
| Forge Dark | 11,13 | 6,89 | 11,13 | 15,07 | 7,90 | 0,42 → 4,89 |
| Copper | 16,30 | 8,96 | 13,04 | 5,26 | 6,78 | 0,33 → 8,33 |
| Copper Dark | 11,25 | 8,50 | 7,40 | 10,78 | 5,71 | 0,14 → 6,36 |
| Ledger | 16,29 | 6,38 | 6,38 | 5,91 | 7,65 | – |
| Ledger Dark | 11,15 | 5,82 | 5,82 | 8,19 | 4,38 | – |
| Vermilion | 17,11 | 6,05 | 12,36 | 4,34 | 4,64 | 0,33 → 9,04 |
| Vermilion Dark | 12,93 | 7,17 | 10,74 | 4,60 | 3,88 | 0,49 → 6,00 |

## Vyřazení starých

Návrh, rozhoduje Olda:

- **Paper a Graphite.** Nahradí je Pebble a Ledger.
- **Depth a Depth Dark.** Třetí motiv ze stejných pěti barev ikony jako Mint a Caret.

Vyřazený motiv zmizí z `ShippedThemes.names`, takže ho nová instalace nezaloží a smazaný se nevrátí. Z telefonu se
sám smaže jen tehdy, když ho uživatel neupravil a není nastavený pro den, noc ani pro aplikaci. Jinak zůstane jako
vlastní motiv.

## Přiřazení aplikacím

Forge, Copper a Vermilion jsou barvy Fortisu, Roburu a Iteru s Lente. Přiřadí se ve stávajícím nastavení motivu pro
aplikaci (`theming/perapp/`). Nic se nenastaví samo.

## Hotovo, když

Platí kapitola 10 zadání. Navíc: barvy i tokeny prošly vývozem a dovozem `.kbtheme` beze změny a `ShippedThemesTest`
i `ReadableKeysTest` berou nové motivy.
