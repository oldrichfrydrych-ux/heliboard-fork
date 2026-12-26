# Tactus: zadání pro Claude Code

Vlastník: Olda Frydrych · 25. prosince 2026 · repozitář `oldrichfrydrych-ux/heliboard-fork`, stav `main` na commitu `39e65ee8`

Cílem je z Tactusu udělat klávesnici, kterou Olda nebude mít důvod měnit za SwiftKey ani Gboard. Největší rezerva je psaní tahem, proto má nejvíc prostoru. Práce je rozdělená do fází T0 až T11 a každá končí něčím, co jde nainstalovat a vyzkoušet.

Popis výchozího stavu vychází ze čtení kódu a poznámek v repozitáři. Při přípravě zadání se nic nesestavovalo ani netestovalo. Kde je něco domněnka, je to napsané.

## 1. Jak začít

Otevři v repozitáři novou session, přilož zadání (nejlépe verzi `.md`, kterou Claude Code přečte bez převodu) a pošli:

Přečti `CLAUDE.md` a pak celé zadání Tactus. Udělej jen fázi T0. Nejdřív ověř, že výchozí stav v zadání pořád odpovídá kódu, a napiš mi rozdíly. Pak mi polož otázky z kapitoly 3, na které potřebuješ odpověď před T1 a T2. Do dalších fází nechoď, dokud nenapíšu.

Další fáze spouštěj po jedné: „Pokračuj fází T1“. Pro každou je lepší nová session.

## 2. Přehled fází

| Fáze | Co z ní Olda bude mít | Kde se pracuje | Čeká na |
|---|---|---|---|
| T0 | Zadání uložené v repozitáři a ověřený výchozí stav | dokumentace | nic |
| T1 | Hesla mimo historii schránky, použitelný dialog zkratek, vysvětlený pád nastavení | schránka, expander, nastavení | R1 |
| T2 | Swipe, který dá přednost běžným slovům | `swipe/` | T0 |
| T3 | Swipe, který rozumí předchozímu slovu a oběma jazykům | `swipe/`, slovníky | T2, R2 |
| T4 | Správné háčky a čárky, učení z oprav | `swipe/` | T3 |
| T5 | Hledání ve schránce, rozpoznané kódy a odkazy | schránka | T1 |
| T6 | Vlastní nastavení pro každou aplikaci na jednom místě | nastavení | R3 |
| T7 | Chytřejší zkratky | `expander/` | T1 |
| T8 | Úpravy označeného textu, odeslání do Iter a Lente | lišta nástrojů | nic |
| T9 | Diktování bez internetu | přepnutí na jinou aplikaci | R4 |
| T10 | Šifrovaná záloha naučených slov | `backup/` | R5 |
| T11 | Podklad k rozhodnutí o neuronovém swipe | jen dokument | T4 |

Doporučené pořadí je podle čísel. T5 až T9 na sobě nezávisí a dají se prohodit.

## 3. Rozhodnutí pro Oldu

Sloupec s návrhem je doporučení, ne Oldovo rozhodnutí. Claude Code se na každé zeptá dřív, než začne fázi, která na něm závisí, a odpověď zapíše do návrhu dané fáze.

| Č. | Otázka | Návrh |
|---|---|---|
| R1 | Má historie schránky ukládat obsah, který aplikace označila jako citlivý? | Neukládat nikdy a nepřidávat na to přepínač. |
| R2 | Nahraješ vlastní věty pro měření swipe? Dosavadní nahrávky jsou jednotlivá slova bez okolního textu. | Ano, aspoň 300 slov ve větách: česky, anglicky a smíšeně. Nahrávky zůstanou mimo veřejný repozitář. |
| R3 | Má profil aplikace kromě motivu řídit i výšku, lištu a zkratky? Návrh z 20. 12. to výslovně vynechal. | Ano, ale jen tyto tři věci. Motiv, návrhy a jazyk už pro jednotlivé aplikace existují. |
| R4 | Kterou aplikaci na diktování vyzkoušet? Claude Code ji sám nestahuje ani neinstaluje. | Začít projektem `aadct/android_transcribe_app`, který uvádí češtinu a návrat na předchozí klávesnici. |
| R5 | Smí naučená slova a osobní slovník opustit telefon v šifrované záloze? Dne 18. 12. jsi rozhodl, že ne. | Povolit jen jako vypnutou volbu s heslem. Historii schránky nezálohovat ani tak. |

## 4. Pravidla pro všechny fáze

- `CLAUDE.md` platí celý. Když se s ním zadání rozchází, zastav se a zeptej.
- Žádné oprávnění `INTERNET`. Slovníky, modely, zkratky i statistiky zůstávají v telefonu.
- Jedna fáze, jedna větev, jeden pull request. Slučuje Olda. Když fáze naroste, rozděl ji a řekni to.
- Před kódem napiš krátký návrh do `docs/superpowers/specs/` a počkej na schválení. U oprav v T1 stačí ukázat změnu ve zprávě.
- Nové věci patří do vlastních souborů. Do původních souborů HeliBoardu jen nejmenší nutné napojení.
- Testy na telefonu spouštěj jen přes `tools/run-device-tests.sh`. Příkaz `connectedInstrumentedAndroidTest` smaže nastavení, zkratky i slovníky.
- Do telefonu instaluj variantu `optimized` podepsanou stejným klíčem jako dosavadní verze.
- Repozitář je veřejný. Nepatří do něj nahrávky psaní, slovníky, klíče, výpisy pádů ani osobní texty.
- Nové anglické texty přidej do `values` i do čtyř variant `en-rGB`, `en-rAU`, `en-rCA` a `en-rIN`.
- Netvrď, že něco funguje, dokud to neprošlo testem nebo na telefonu. Co musí vyzkoušet Olda rukou, vypiš na konci fáze jako krátký seznam.

## 5. Čím se měří swipe

Bez měření se ve swipe nic nemění. Výchozí čísla jsou z poznámky `2026-12-20-real-index-weight-sweep.md`: 850 nahraných tahů, slovník o 300 000 slovech.

| Ukazatel | Dnes | Cíl |
|---|---|---|
| Správné slovo na prvním místě | 62,0 % | 90 % |
| Správné slovo v první trojici | 80,9 % | 97 % |
| Doba vyhodnocení, 95 % tahů | 12 až 21 ms | pod 50 ms |
| Paměť indexu slov | 14,6 MB | pod 30 MB pro celý swipe |

- Starou a novou verzi porovnávej na stejných tazích po dvojicích: kolik jich změna opravila a kolik pokazila. Rozdíl dvou procent při 850 tazích může být náhoda (hranice šumu je asi 3,4 bodu).
- Do aplikace jde jen změna, u které je zlepšení průkazné a doba vyhodnocení zůstane v limitu. Když nepomůže, zapiš výsledek a kód neslučuj.
- Každou změnu měř zvlášť. Zadané cíle 90 a 97 % jsou cíl celku T2 až T4 a případně T11, ne podmínka jedné fáze.

## 6. Fáze

### T0 · Příprava

Zadání musí být v repozitáři, protože na minulé zadání odkazují dokumenty, ale samo v něm chybí.

#### Výchozí stav

- Starší návrhy citují položky F1 až F11 ze zadání, které v repozitáři není. Proto má tohle zadání označení T0 až T11.

#### Úkoly

1. Ulož toto zadání beze změny obsahu jako `docs/superpowers/specs/2026-12-25-tactus-ultimate-assignment.md`.
2. Porovnej výchozí stav u každé fáze s aktuálním `main` a vypiš, co už neplatí.
3. Spusť `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests` a zapiš výsledek. Očekává se nula chyb.
4. Ověř, že jsou k dispozici soubory `real-index.bin` a `gestures.json`. Leží mimo repozitář. Když chybí, řekni to před T2.

#### Hotovo, když

- Zadání je v pull requestu a Olda má seznam rozdílů a otázek.

### T1 · Rychlé opravy

Pět malých věcí, které dnes překážejí nebo jsou rizikové. Každá má vlastní commit.

#### Výchozí stav

- Schránka: `fetchPrimaryClip()` v `ClipboardHistoryManager.kt` uloží každý text, i když je označený jako citlivý. Kontrola `isClipSensitive()` jen zakryje návrh v liště hvězdičkami. Historie maže záznamy ve výchozím stavu po 10 minutách, ale jsou v čitelné podobě.
- Dialog zkratky: s otevřenou klávesnicí nejde dosáhnout na Uložit. `EditSnippetDialog` nezapíná `scrollContent`, takže se obsah neposouvá.
- Nápověda: text `expander_placeholder_help` nezmiňuje `{input:}` a `{choice:}`.
- Prázdný seznam zkratek nic neukáže a nevysvětlí.
- Pád nastavení z 22. 12.: svisle posuvný obsah byl vložen do jiného posuvného seznamu. Obrazovka se zatím nenašla. Cesta k uloženému výpisu je v poznámce `2026-12-23-f7-f11-walk-results.md`. Druhý výpis, z 16. 12., je pád při startu.

#### Úkoly

1. Citlivý obsah neukládej do historie. Návrh vložení v liště s hvězdičkami zachovej. Přidej test pro citlivý i běžný text.
2. Zařiď, aby Zrušit a Uložit byly vidět i s otevřenou klávesnicí, na výšku i na šířku.
3. Doplň nápovědu o obě chybějící značky.
4. Přidej prázdný stav s jednou větou a příkladem zkratky.
5. Najdi obrazovku, která padá: zkus výpis přeložit pomocí `mapping.txt` z daného sestavení, a když chybí, projdi obrazovky včetně hledání v nastavení. Oprav ji až po zopakování chyby. U druhého výpisu ověř, jestli ho už neřeší pozdější změna.

#### Hotovo, když

- Heslo zkopírované ze správce hesel není v historii schránky.
- Zkratku jde založit a uložit bez zavírání klávesnice.
- Pád má popsanou příčinu a test, nebo je napsáno, co přesně bylo vyzkoušeno a proč se nenašel.

### T2 · Swipe: četnost slov

Běžné slovo má vyhrát nad vzácným, když tah odpovídá oběma.

#### Výchozí stav

- `IndexBuilder.fromProbabilities()` převádí četnost na pořadí ve slovníku a pořadí dělí rovnoměrně. Mezi 100. a 1000. nejčastějším slovem je pak ve výsledku rozdíl asi 0,0004 bodu, s logaritmem pořadí by byl asi 0,013.
- Domněnka: proto vyšla nejlépe malá váha četnosti 0,15. Měření to potvrdí, nebo vyvrátí.
- Převod na pořadí má důvod: slovníky mají každý své měřítko a čeština s angličtinou musí zůstat srovnatelné.

#### Úkoly

1. Rozšiř uložený index o původní četnost a jazyk slova. Jazyk bude potřebovat T3, takže se formát změní jen jednou.
2. Zvyš `WordIndex.VERSION`. Otisk indexu hlídá jen změnu slovníků, takže by telefon jinak dál používal starý soubor a změna by se neprojevila.
3. Vytvoř na telefonu nový měřicí index. Ten stávající má jen pořadí a četnost z něj zpětně nezískáš.
4. Porovnej tři výpočty: dnešní pořadí, logaritmus pořadí a četnost přímo ze slovníku. Pro každý znovu projdi váhu četnosti, protože se mění měřítko.
5. Zkontroluj naučená slova v `PersonalWords`. Procházejí stejným výpočtem, ale slovník je malý, takže by mohla dostat příliš vysokou váhu.

#### Hotovo, když

- Poznámka v `docs/superpowers/notes/` obsahuje tabulku všech tří variant včetně počtu opravených a pokažených tahů.
- Vítězná varianta je v aplikaci, nebo je zapsáno, že žádná průkazně nepomohla.
- Po aktualizaci se index na telefonu sám přestaví a swipe mezitím nespadne.

### T3 · Swipe: předchozí slovo a dva jazyky

Ve větě „pošli mi feedback k tomu reportu“ má swipe trefit česká i anglická slova bez přepínání.

#### Výchozí stav

- `getNgramProbability()` v `DictionaryFacilitatorImpl.kt` se ptá jen hlavního slovníku prvního jazyka. Druhý jazyk ani naučené dvojice slov se nepoužijí. Komentář to popisuje jako záměr, takže ho uprav spolu s kódem.
- Při ťukání se jazyky váží podle toho, čím zrovna píšeš (`LocaleWeighting`). Vlastní swipe tuhle váhu nedostává a sloučený index si nepamatuje, z jakého slovníku slovo je.
- Nahrané tahy neobsahují předchozí slovo. Kontext se na nich nedá změřit.

#### Úkoly

1. Rozšiř měřicí nástroj o předchozí slova a pomoz Oldovi nahrát věty podle R2. Výsledky uváděj zvlášť pro češtinu, angličtinu a smíšené věty.
2. Kontext ber ze všech zapnutých jazyků. Naučené dvojice přidej jako samostatný krok, protože mají jiné měřítko.
3. Přidej mírnou výhodu jazyku, kterým se právě píše. Začni stejným krokem 0,05 jako `LocaleWeighting`.
4. Změř i váhu kontextu `CONTEXT_WEIGHT`. Dnešních 0,35 je odhad, který se nikdy neměřil.

#### Hotovo, když

- Smíšené věty jsou průkazně lepší a čistě české ani anglické se nezhoršily.
- Bez předchozího slova a s jedním jazykem se výsledky nezměnily.

Zastav se: Bez nahraných vět z R2 můžeš připravit kód a testy, ale nenastavuj váhy odhadem a neslučuj.

### T4 · Swipe: háčky, rychlost prstu a učení

Dál/dal, ráda/řada nebo věci/věcí mají na klávesnici stejný tah. Rozhodnout musí četnost, kontext a zvyk, ne tvar.

#### Výchozí stav

- Podle odhadu z veřejného seznamu českých slov sdílí tah s jiným slovem asi 72 % běžného textu. Je to odhad velikosti problému, ne měření Tactusu.
- Dekodér počítá tvar pro každou variantu zvlášť a varianty zabírají místa v osmičce kandidátů.
- Čas každého bodu se nahrává (`SwipePoint.millis`), ale do skóre nevstupuje.
- První Backspace po swipe nabídne další kandidáty. Neukládá se ale, které slovo bylo opraveno na které.

#### Úkoly

1. Nejdřív rozděl dnešní chyby na dvě skupiny: správný tah se špatným tvarem slova a úplně jiné slovo. Podle poměru urči pořadí dalších kroků.
2. Slova se stejným tahem hodnoť jednou a tvar vyber podle četnosti, jazyka a kontextu. Ostatní tvary nech v nabídce.
3. Skupiny odvozuj z rozložení kláves (`KeyMap`), ne odstraněním diakritiky. Když má ě nebo š vlastní klávesu, tah je jiný.
4. Zkus zpomalení prstu nad písmenem jako samostatný signál. Porovnání tvaru nech nezávislé na rychlosti, jak je dnes.
5. Navrhni učení z oprav: když Olda místo „dal“ vybere „dál“, příště to má vliv. Drž se pravidel pro naučená slova: nic v anonymním režimu ani v polích s heslem a možnost vše smazat.

#### Hotovo, když

- Každý ze tří kroků má vlastní měření a jde vypnout nebo vrátit samostatně.
- Poznámka říká, kolik chyb zbývá a jakého druhu jsou. To je podklad pro T11.

### T5 · Schránka: hledání a rozpoznání

Najít starší záznam bez rolování a vložit jen tu část, kterou Olda potřebuje.

#### Výchozí stav

- Hledání v historii chybí. Záznamy jde připínat, mazat přejetím a měnit na zkratku.
- Mazání přejetím pracuje s pořadím v seznamu (`canRemove`, `removeEntry`). Ve vyfiltrovaném seznamu by smazalo jiný záznam.

#### Úkoly

1. Převeď mazání na identifikátor záznamu a pokryj ho testem. Teprve pak přidej filtr.
2. Přidej hledání bez ohledu na velikost písmen a diakritiku. Jako vzor pro psaní do pole uvnitř klávesnice slouží `EmojiSearchActivity`.
3. V textu rozpoznej jednorázový kód, odkaz, e-mail, telefon a IBAN. U IBANu ověř kontrolní číslice. Nabídni vložení samotné části.
4. Rozpoznávej jen v telefonu a jen z toho, co už je ve schránce. Nežádej o přístup k SMS.

#### Hotovo, když

- Smazání a připnutí ve vyfiltrovaném seznamu zasáhne správný záznam.
- Citlivý obsah z T1 se neobjeví ani v hledání.

### T6 · Profil aplikace

Jedna obrazovka, kde je pro vybranou aplikaci vidět a jde změnit vše, co se v ní chová jinak.

#### Výchozí stav

- Pro jednotlivé aplikace už existuje denní a noční motiv, vynucené návrhy a pamatování posledního jazyka (`save_subtype_per_app`, ve výchozím stavu vypnuté). Každé je jinde.

#### Úkoly

1. Navrhni společnou obrazovku a před kódem ukaž její náčrt.
2. Přidej výšku klávesnice, připnuté nástroje v liště a výchozí složku zkratek.
3. Zachovej dosavadní klíče nastavení. Nic, co má Olda nastavené, se nesmí ztratit ani přesunout.
4. Před změnou a po ní změř otevření klávesnice pomocí `tools/measure-keyboard-show.sh`.

#### Hotovo, když

- Aplikace bez profilu se chová přesně jako dnes.
- Přepínání mezi aplikacemi není měřitelně pomalejší a zbytečně nepřekresluje klávesnici.

### T7 · Chytřejší zkratky

Méně vyplňování ve formulářích a zkratky, které se hodí do dané situace.

#### Výchozí stav

- Zkratky umí datum s posunem, čas, schránku, výběr, vnořené zkratky, vstupní pole, volby, název a složku. Výchozí hodnoty polí a pamatování posledních hodnot chybí.

#### Úkoly

1. Přidej výchozí hodnotu pole a volitelné předvyplnění posledně použité hodnoty.
2. Přidej omezení zkratky na vybrané aplikace.
3. Přidej propojené volby: jeden výběr, třeba „pan / paní“, změní víc míst v textu. Automatické skloňování nedělej.
4. Přidej jednoduché výpočty s čísly z polí, bez obecného skriptování.
5. Zvyš verzi exportu v `SnippetFile`. Starší soubory musí jít dál načíst.

#### Hotovo, když

- Všechny dnešní zkratky fungují beze změny.
- Poslední hodnoty se neukládají v anonymním režimu, neodcházejí v automatické záloze a jdou smazat.
- Nové značky mají testy, které hlídají zápis závorek a číslic bezpečný pro Android, jako dnešní `PlaceholdersTest`.

Zastav se: Přesný zápis nových značek nech schválit před kódem. Později se mění těžko.

### T8 · Úpravy textu a propojení s Iter a Lente

Rychle upravit označený text a poslat ho jako úkol nebo událost.

#### Výchozí stav

- Změna velikosti písmen u označeného textu v základu existuje. Nejdřív ověř, co přesně umí.
- Klávesnice už dnes umí otevřít vlastní obrazovku s předvyplněným textem (`ClipToSnippet`). To je vzor pro odeslání textu ven.

#### Úkoly

1. Přidej odstranění diakritiky, vyčištění mezer a vložení bez formátování. U formátování nejdřív ověř, jestli ho dnešní vložení vůbec přenáší.
2. Každá úprava musí jít vrátit jedním krokem.
3. Zjisti, jestli Iter (`task-app`) a Lente (`calendar`) přijímají text z jiné aplikace. Když ne, napiš přesně, co v nich chybí. Tahle session je neupravuje.
4. Přidej akce Úkol a Událost. Když cílová aplikace není nainstalovaná, akci nezobrazuj.

#### Hotovo, když

- Bez označeného textu žádná úprava nic nezmění.
- Do Iter a Lente odejde text jen po klepnutí na akci.

### T9 · Diktování bez internetu

Mluvit česky, anglicky i smíšeně a vrátit se rovnou do Tactusu.

#### Výchozí stav

- Klávesa mikrofonu už přepíná na nainstalovanou hlasovou aplikaci (`switchToShortcutIme`). Vlastní rozpoznávání řeči není potřeba.
- Popis projektu `aadct/android_transcribe_app` uvádí češtinu a automatický návrat na předchozí klávesnici. Nikdo to na Oldově telefonu nezkoušel.

#### Úkoly

1. Připrav Oldovi krátký postup vyzkoušení: jedna věta česky, jedna anglicky, jedna smíšená, a zpět do Tactusu.
2. Podle výsledku oprav jen to, co v Tactusu nefunguje.
3. Když žádná hlasová aplikace není, vysvětli to v nastavení místo tichého nezobrazení klávesy.

#### Hotovo, když

- Text se vloží do správného pole a vrátí se Tactus.
- V Tactusu nepřibylo oprávnění k mikrofonu ani k internetu.

Zastav se: Aplikaci vybírá a instaluje Olda (R4). Když návrat nejde spolehlivě, popiš proč a nevkládej rozpoznávání řeči do Tactusu.

### T10 · Šifrovaná záloha

O naučená slova se při ztrátě telefonu nemá přijít.

#### Výchozí stav

- Automatická záloha podle rozhodnutí z 18. 12. vynechává naučená slova, osobní slovník i schránku. Ruční záloha je obsahuje a šifrovaná není.

#### Úkoly

1. Po souhlasu v R5 přidej samostatnou volbu, ve výchozím stavu vypnutou.
2. Použij šifrování, které má Android vestavěné, a klíč odvozený z hesla. Nepřidávej knihovnu.
3. Do obrazovky napiš jasně, že bez hesla zálohu nejde obnovit.
4. Obnovu vyzkoušej na čisté instalaci, ne jen na telefonu, kde záloha vznikla.

#### Hotovo, když

- Špatné heslo nebo poškozený soubor nic nepřepíše.
- Dosavadní automatická záloha se nezměnila a jde dál obnovit.

Zastav se: Bez Oldova výslovného souhlasu v R5 fázi vynech.

### T11 · Rozhodnutí o neuronovém swipe

Výstupem je dokument na dvě strany, žádný kód.

#### Výchozí stav

- Poznámka `2026-12-12-neural-swipe-landscape.md` popisuje modely FUTO. Olda jejich hotové váhy odmítl kvůli povinné zmínce, takže zbývá trénink vlastního modelu.
- FUTO v ní uvádí pro nový jazyk bez doučení 83 % na prvním místě a 91 % v první trojici. Je to jejich číslo a na češtině se neověřilo.

#### Úkoly

1. Shrň, kam se swipe dostal po T4 a jaké chyby zbývají.
2. Porovnej tři cesty: skončit u dnešního řešení, natrénovat vlastní model, nebo znovu zvážit váhy FUTO.
3. U každé uveď očekávaný přínos, potřebná data, kde by se trénovalo, licenci, nové závislosti a velikost aplikace.
4. Doporuč jednu a napiš, co by doporučení změnilo.

#### Hotovo, když

- Olda se může rozhodnout bez čtení dalších poznámek.

Zastav se: Žádný trénink, stahování modelů ani nová závislost bez Oldova rozhodnutí.

## 7. Co do zadání nepatří

- Rozebírání SwiftKey, Gboardu nebo jiných uzavřených aplikací.
- Cloudové funkce, účty a synchronizace.
- Němčina a další jazyky.
- Vydání v obchodě Play a podpora jiných telefonů.
- Import víceřádkových zkratek z espanso. Olda je 19. 12. vynechal a zatím to platí.
- Velké přestavby kódu, které nejsou nutné pro danou fázi.

## 8. Jak má skončit každá fáze

Na konec fáze napiš Oldovi česky a bez žargonu:

1. Co je teď v klávesnici jinak, jednou až třemi větami.
2. Co je ověřené testem, co na telefonu a co ověřené není.
3. Co má Olda vyzkoušet rukou, nejvýš pět bodů.
4. Co jsi našel navíc a neopravil.
5. Odkaz na pull request a návrh dalšího kroku.
