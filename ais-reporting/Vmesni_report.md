# Bistra: priprava specifikacij in konteksta za agentni razvoj kode

## 1. Osnovni podatki

Številka skupine: 6

Člana: Peter Šavron, Tim Tisak

Izbran tip projekta: B (agentni razvoj kode)

## 2. Opis teme in problema

Glavna težava, ki jo bomo s projektom reševali, je predelava specifikacij za razvoj kode oziroma razvoj, voden s specifikacijami (_spec-driven development_). Osredotočili se bomo na dve tematiki: kako preveriti in izboljšati kakovost specifikacij ter kako posredovati specifikacije agentu LLM, da bo njegovo delovanje čim bolj učinkovito.

**AS-IS:** razvijalec ročno prebere specifikacije, izbere gradivo za nalogo in usmerja kodirnega agenta. Razpršene zahteve, podvojena pravila in odvisnosti med razdelki otežujejo pripravo konteksta. Nejasnosti pogosto odkrijemo šele pri implementaciji, po spremembi dokumenta pa je treba ponovno preveriti relevantne zahteve. Obsega teh težav še nismo izmerili.

**TO-BE:** Bistra uvozi specifikacije, ohrani njihov izvor in različice ter jih predela v povezane razdelke in graf arhitekture. Za razvojno nalogo pripravi zahteve, skupna pravila in ustrezen vzorec. Nejasnosti preda človeku, potrjeni kontekst pa kodirnemu agentu. Rezultat preverijo neodvisni sprejemni testi in človek.

## 3. Kakovost specifikacij

Ohranjamo štiri vidike kakovosti iz [predstavitve projekta](<Predstavitev projekta.md>):

- **Izčrpnost:** opis zahtevanega vedenja vseh akterjev, pozitivnih, alternativnih in negativnih scenarijev ter preverljivih rezultatov.
- **Strukturiranost:** smiselna razdelitev vsebine, skupne definicije in sklici namesto ponavljanja pravil.
- **Konsistentnost:** enotno izrazje, odsotnost nasprotujočih si zahtev in skladnost z implementacijo.
- **Sledljivost:** pregled sprememb ter povezav med izvorno zahtevo, razvojno nalogo in kodo.

Razčlenjevalnik bo preverjal strukturo in izvorne vrstice, LLM pa bo predlagal povezave, odpravo podvajanja in vprašanja. Manjkajoče informacije in vsebinske spremembe bo moral potrditi uporabnik. Izpolnjen arhitekturni vzorec ali uspešni testi sami po sebi še ne bodo dokaz popolnosti poslovnih zahtev.

## 4. Pristop in tehnična zasnova

### Predelava izvornih specifikacij

Izvorno specifikacijo bomo s pomočjo agentov LLM in orodij za pretvorbo dokumentov predelali v pomensko zaključene strani Markdown z okvirno velikostjo 500–1000 žetonov in sklici na povezane strani. Skupne definicije bomo izločili iz ponovitev, nejasnosti označili za uporabnika in uskladili izrazje.

Prvi korak bo deterministična razdelitev Markdowna po naslovih in hierarhiji; pomenska obdelava bo sledila pozneje. Načrtovani `SpecSource` določa vir, `Spec` stanje dokumenta, `RawSpec` objavljeno besedilo in `SpecNode` razdelek s sklicem na različico ter izvorne vrstice. Ponovni uvoz ne sme podvajati podatkov, napaka pa mora ohraniti zadnjo uspešno objavo. Podrobnosti določa [predlog SpecSource](../docs/todo/SpecSource.md).

### Priprava arhitekture in implementacija

Predelane specifikacije bomo preslikali v vozlišča grafa arhitekture. Uporabniško določeni [vzorci](../docs/features/Pattern.md) bodo opisovali obvezne, prepovedane in pogojne lastnosti ter povezave vozlišč. Manjkajoča obvezna informacija bo sprožila vprašanje uporabniku. Vozlišča bodo povezovala zahteve z implementacijo; cilj je struktura, ki je natančnejša od Markdowna, vendar še ni psevdokoda.

Za vzorec bo mogoče priložiti [primer kode](../docs/features/CodePattern.md) za izbrani jezik in ogrodje. Kodirni agent bo na tej podlagi implementiral omejeno nalogo, zagnal gradnjo in teste ter oddal spremembo in rezultate. Človek bo potrdil zahteve in sprejel kodo. Agent za pripravo konteksta bo smel brati specifikacije in predlagati povezave; kodirni agent pa v ločeni delovni kopiji brati in urejati dovoljeno kodo, pregledovati razlike z Gitom ter zaganjati gradnjo in teste. Dostopa do razkritih skrivnosti in spreminjanja sprejemnih testov ali zahtev ne bo imel.

### Tehnologije

Aplikacija uporablja Java 21, Maven in Quarkus/CDI. CLI temelji na Picocli in JLine, lokalna hramba pa na datotečnem sistemu in ArcadeDB. Modul `api-cli` izpostavlja ukaze, `core` vsebuje modele in poslovna pravila, `integration-local-storage` pa izvaja shranjevanje. Razdelitev opisuje [zasnova modulov](../docs/MavenModules.md).

Quarkus/CDI izberemo za sestavljanje storitev z injiciranjem, Picocli/JLine za ukaze in interaktivne vnose, ArcadeDB za graf povezav ter datoteke za besedilno vsebino. Git/JGit bo omogočal pregled zgodovine, LangChain4j povezavo agentnih korakov z Javo, Tika pa zaznavanje tipov dokumentov.

Za agentne korake načrtujemo LangChain4j ali primerljivo knjižnico, za zgodovino uvoženih specifikacij Git/JGit, za zaznavanje tipov dokumentov pa Apache Tika Core. Te povezave še niso vključene v oddajno različico. Spodnji diagram prikazuje ciljni potek, pri katerem so uvoz, graf in agentni koraki še načrtovani:

```mermaid
flowchart LR
    U["Uporabnik"] --> CLI["CLI"]
    CLI --> S["Uvoz in povezane specifikacije"]
    S --> G["Graf arhitekture in vzorci"]
    G --> A["Kodirni agent"]
    A --> T["Gradnja in neodvisni testi"]
    T --> P["Pregled človeka"]
    S --- H["Datoteke, Git in ArcadeDB"]
    G --- H
```

## 5. Cilji, obseg in pričakovani rezultati

| Cilj | Dokaz doseganja |
| --- | --- |
| C1: registracija lokalnega vira | Uspešna registracija in zavrnitev nedovoljenega dostopa ali neveljavne poti. |
| C2: sledljiv uvoz | Znani izvorna pot, različica in normalizirano besedilo. |
| C3: hierarhija razdelkov | Ujemanje vozlišč, povezav in vrstic z označenim korpusom. |
| C4: ponovljiv in varen uvoz | Brez podvajanja; napaka ohrani zadnjo uspešno objavo. |
| C5: kontekst za nalogo | Izvoz relevantnih zahtev, skupnih pravil in izvornih sklicev. |
| C6: evalvacija implementacije | Primerjava pravilnosti, žetonov, časa in posegov človeka. |

Prva različica bo podpirala lokalne datoteke Markdown in navadno besedilo UTF-8, s predvideno omejitvijo 16 MiB na dokument. C1–C4 so prvi funkcionalni korak, C5–C6 nadaljevanje z enim preprostim arhitekturnim vzorcem.

Širša zasnova iz predstavitve vključuje PDF/DOCX, zunanje agente prek MCP ter poizvedovanje po povezani dokumentaciji. Te možnosti, spletni vmesnik in oblačna namestitev ostajajo poznejše razširitve. Poslovne prioritete, spremembe zahtev, sprejem kode in produkcijsko namestitev bo potrjeval človek.

Avtomatizirali bomo omejeni del razvojnega cikla: vhod bodo potrjene specifikacije in naloga, izhod pa sprememba kode s kontekstom in rezultati testov. Lokalna hramba in evalvacijski klici LLM bodo resnični; Personal Task List bo namensko testno gradivo, simulacije pa bodo namenjene le izoliranim testom integracij.

Preverili bomo, ali pripravljeni kontekst omogoča primerljivo pravilnost implementacije ob manjši skupni porabi žetonov in ali prihranek odtehta pripravo konteksta. Prva evalvacija bo uporabila demonstracijsko specifikacijo; preverjanje na dokumentaciji drugih projektov bo zahtevalo dovoljenja za uporabo in upoštevanje NDA-jev.

## 6. Primer razvojne naloge

[Personal Task List](../examples/task-list/SPEC.md) je ločena brskalniška aplikacija za evalvacijo; Bistra ostaja Java CLI. Primer **TASK 01 – dodajanje opravila** ima naslednje sprejemne kriterije:

| Vnos ali dejanje | Pričakovani rezultat |
| --- | --- |
| Add ali Enter z veljavnim naslovom | Natanko eno novo opravilo; vnos se izprazni. |
| `  Buy milk  ` | Naslov se shrani kot `Buy milk`. |
| Prazen vnos, sami presledki ali 121 znakov | Sporočilo ob vnosu; seznam se ne spremeni. Naslov s 120 znaki je sprejet. |
| Dvakrat isti naslov | Dve opravili z različnima stabilnima `id`. |
| Besedilo HTML | Prikaz kot besedilo brez izvajanja kode. |

Novo opravilo ima `completed=false` in čas `createdAt`; seznam ohrani vrstni red ustvarjanja. Kontekst mora zato povezati TASK 01 z modelom Task, pravili prikaza iz TASK 02 in postavitvijo vmesnika. Če je hramba že del začetne različice, vključi še ustrezna pravila TASK 06. Vsako pravilo spremlja sklic na izvorno različico.

Predlagana izvedba uporablja HTML/CSS in module JavaScript po vzorcu ločitve vmesnika, storitve in repozitorija: `TaskForm` zajame vnos, `TaskService` validira in ustvari model, `TaskList` izriše rezultat, `TaskRepository` pa dostopa do `localStorage`. Vmesnik kliče storitev, ta pa repozitorij. Predvideni so `crypto.randomUUID()` za identiteto, ISO 8601 za čas in `textContent` za varen izpis. Vedenje ob nedostopni hrambi mora pred implementacijo potrditi človek.

Pred implementacijo se na podlagi potrjenih zahtev pripravijo neodvisni testi Playwright. Agent za pripravo konteksta nato poveže zahteve; kodirni agent izdela model in storitev, zatem poveže obrazec, prikaz in obstoječo hrambo ter zažene teste. Napake popravlja po rezultatih testov v omejitvah iz poglavja 7. Sprejem zahteva vse uspešne obvezne teste in človeški pregled pokritosti zahtev ter obsega sprememb. Nejasna zahteva ali neuspeh po dovoljenih popravkih pomeni predajo človeku. Demonstracijska aplikacija še ni izdelana.

## 7. Načrt evalvacije

### Priprava specifikacij

Ročno označeni korpus bo referenca za hierarhijo, povezave in izvorne vrstice. Preverili bomo različne zapise naslovov, Unicode, kodne bloke in dokumente brez naslovov ter ponovni uvoz ob spremembah, premikih in izbrisih. Negativni scenariji bodo zajemali neveljaven UTF-8, prevelike ali neberljive datoteke, delni pregled, sočasne spremembe in prekinitev pred objavo. Zahtevana sta jasna napaka in ohranitev zadnje uspešne različice.

### Primerjava agentnega razvoja

Primerjali bomo **izvorno specifikacijo (AS-IS)** in **kontekst Bistre (TO-BE)** pri šestih nalogah: dodajanju, prikazu, spreminjanju dokončanosti, brisanju, filtriranju in ohranjanju po ponovnem nalaganju. Tri ponovitve v obeh pogojih pomenijo **36 izvedb**.

Vsaka naloga bo imela enak začetni commit v obeh pogojih, svežo delovno kopijo in pogovor ter iste nastavitve modela, orodja in sprejemne teste. Vrstni red pogojev bomo izmenjevali, kontekst zamrznili pred meritvami, potrjena pojasnila in tehnična pravila pa omogočili obema pogojema. TO-BE ne bo imel dodatnega dostopa do celotne specifikacije. Izvedba bo omejena na 15 minut in največ dva kroga popravkov po začetnem predlogu.

| Metrika | Merjenje in cilj |
| --- | --- |
| Sledljivost | Pravilni razdelki in povezave; 100 % vozlišč z veljavnim dokumentom, različico in vrsticami na korpusu. |
| Pravilnost implementacije | Delež izvedb z vsemi uspešnimi obveznimi testi in delež uspešnih posameznih testov; TO-BE vsaj na ravni AS-IS. |
| Žetoni | Vhodni, izhodni in dodatno obračunani žetoni, tudi pri popravkih; cilj vsaj 20 % manj na nalogo ob primerljivi pravilnosti. |
| Čas | Priprava konteksta, klici modela in testi; aktivno delo človeka ločeno. |
| Posegi človeka | Vsebinska pojasnila in usmeritve; končni pregled ločeno. Ročni popravek kode pomeni neuspeh agenta. |

V analizo bomo vključili tudi neuspešne izvedbe in strošek priprave konteksta. Tega bomo prikazali posebej, v celoti pri eni nalogi in enakomerno porazdeljenega med šest nalog. Za vsako izvedbo bomo shranili različice kode in dokumentov, model, poziv, kontekst, spremembo kode, rezultate testov, porabo, čas in posege človeka. Napaka orodja ali prekoračitev omejitve bo zaključila izvedbo z zabeleženim neuspehom.

Rezultate bomo prikazali po nalogah z medianami in razponi. Kratka, urejena specifikacija in majhen vzorec omejujeta posploševanje na druge projekte in modele. Primerjava bo preverjala skupni učinek izbora in predstavitve konteksta. Glavna tveganja so izpuščene zahteve, zastarel kontekst in previsok strošek priprave; obravnavali jih bomo s pregledom pokritosti, vezavo na različice in ločenim merjenjem priprave.

## 8. Trenutno stanje in naslednji koraki

| Del | Stanje |
| --- | --- |
| Večmodulna aplikacija, CLI in lokalna hramba | Implementirani ukazi za [uporabnike](../docs/api/cli/User.md), [delovne prostore](../docs/api/cli/Workspace.md), [seje](../docs/api/cli/Session.md) in [skrivnosti](../docs/features/Secret.md). CLI za seje še nima izbire z `--workspace` ali `session stop --global`. |
| Uvoz, zgodovina in `SpecNode` | Načrtovano; C1–C4 še niso doseženi. |
| Kontekst, agenti in evalvacija | Načrtovano; C5–C6 še nista dosežena. Primerjalnih rezultatov še ni. |

Implementirani deli zagotavljajo podporni temelj za identiteto uporabnika, dostop in lokalno hrambo; še ne pomenijo doseganja ciljev C1–C6. Sledijo uvoz in razčlenjevanje s testi C1–C4, izvoz konteksta ter primerjava C5–C6.
