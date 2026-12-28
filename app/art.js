// 128bit family pixel art. Shared file: keep the copies in every app's app/ folder identical.
// Usage: <script src="art.js" data-scene="train|station|city|sky" data-emoji data-keep=".user-text"></script>
// Everything is drawn in code from the theme's own colours, so icons, keycaps and the header scene
// all follow the colour picker.
//   ART.icon('pan')   → inline SVG sprite (16×16)
//   ART.glyph('pi')   → one-colour symbol (8×8, sized and coloured like the text)
//   ART.mount(el)     → paint the animated scene behind el;  ART.go() → send something through it
// With data-emoji, every emoji the app shows turns into a sprite as it appears. Ones without a
// drawing are pixelated from the phone's own emoji. Text inside data-keep is left alone.
window.ART = (() => {
  const cfg = document.currentScript?.dataset || {};
  const root = document.documentElement;
  const v = n => getComputedStyle(root).getPropertyValue('--' + n).trim();
  const rgb = h => { const n = parseInt(h.slice(1), 16); return [(n >> 16) & 255, (n >> 8) & 255, n & 255]; };
  const mix = (a, b, t) => { const x = rgb(a), y = rgb(b); return '#' + x.map((c, i) => Math.round(c + (y[i] - c) * t).toString(16).padStart(2, '0')).join(''); };

  /* ---------- sprites ---------- */
  // One letter per colour. Capital = lit side, lower case = body, third letter = shaded side.
  const INKS = {
    k: '#0a0a12',
    O: 'color-mix(in srgb,var(--accent) 55%,#fff)', o: 'var(--accent)', q: 'color-mix(in srgb,var(--accent) 62%,#1a0a2a)',
    T: 'color-mix(in srgb,var(--second) 50%,#fff)', t: 'var(--second)', d: 'color-mix(in srgb,var(--second) 55%,#0a0a2a)',
    B: 'color-mix(in srgb,var(--third) 50%,#fff)', b: 'var(--third)', p: 'color-mix(in srgb,var(--third) 55%,#0a0a2a)',
    w: '#ffffff', W: '#d5d9ec', g: '#9aa0bd', s: '#5b6080', S: '#34384f',
    R: '#ff9a8a', r: '#ee4b4b', u: '#9c1f3c', Y: '#fff3b0', y: '#ffd23f', a: '#d98a1f',
    N: '#d9a066', n: '#a5673f', m: '#663931', E: '#a8f07a', e: '#4cc04a', f: '#1f7a4a',
    l: 'var(--lcd)', L: 'var(--lcd-ink)'
  };
  const ICONS = {
    calc: `
..kkkkkkkkkkkk..
.kOOOOOOOOOOook.
.kOkkkkkkkkkkqk.
.kOklllllllLkqk.
.kOkllLlLLlLkqk.
.kOkllLlLllLkqk.
.kOkkkkkkkkkkqk.
.kOooooooooooqk.
.kowWowWowWoTtk.
.kogsogsogsotdk.
.kooooooooooqqk.
.kowWowWowWoRrk.
.kogsogsogsoruk.
.kqqqqqqqqqqqqk.
..kkkkkkkkkkkk..
................`,
    graph: `
kkkkkkkkkkkkkkkk
kSSSSSSSSSSSSSSk
kSWSSSSSSSSSSOSk
kSWSSSSSSSSSSOSk
kSWSSTTSSSSSOoSk
kSWSTttTSSSSOoSk
kSWTtSStTSSOoqSk
kSWtdSSStTOoqSSk
kSWdSSSSSoTqSSSk
kSWSSSSSOotTSSSk
kSWSSSSOoqSttSTk
kSWSSOOoqSSdttdk
kSWoooqSSSSSddSk
kSwwwwwwwwwwwwSk
kSSSSSSSSSSSSSSk
kkkkkkkkkkkkkkkk`,
    pan: `
................
...kkkkkk.......
..kssggggkk.....
.ksSSSSSSggk....
.ksSwwwwSSSgk...
kgSwwwYYwwSSk...
kgSwwYyyawwSk...
kgSwwyyyaWwSk...
kgSSwwaaWwwSkk..
.ksSWwwwwwWSknk.
.kgSSWWwwWSSkNnk
..kgsSSSSSSkkkNn
...kkggsskk..kkN
.....kkkk......k
................
................`,
    bars: `
................
...........kkkk.
...........kOok.
...........kOoqk
......kkkk.kOoqk
......kTtk.kOoqk
......kTtdkkOoqk
......kTtdkkOoqk
.kkkk.kTtdkkOoqk
.kBbk.kTtdkkOoqk
.kBbpkkTtdkkOoqk
.kBbpkkTtdkkOoqk
.kBbpkkTtdkkOoqk
kkkkkkkkkkkkkkkk
kWWggggggggggssk
kkkkkkkkkkkkkkkk`,
    palette: `
.....kkkkkkk....
...kkNNNNNNNkk..
..kNNNRrNNyYNNk.
.kNNNNrrNNyyNNnk
.kNBbNNNNNNNNNnk
kNNbbNNNNNNEeNnk
kNNNNNNNNNNeeNnk
kNTtNNNkkkNNNnk.
kNttNNk..kNNnk..
kNNNNNk...kkk...
.kNOoNNkk.......
.kNooNNNNkk.....
..knNNNNNnnk....
...kknnnnnk.....
.....kkkkk......
................`,
    clock: `
.....kkkkkk.....
...kkOOOOookk...
..kOowwwwwwoqk..
.kOwwwwkkwwwwqk.
.kowwwwkkwwwWqk.
kOwwwwwkkwwwwWqk
kowwwwwkkwwwwWqk
kowkwwwkkwwwkWqk
kowwwwwwrrwwwWqk
kowwwwwwwrrwWWqk
kowwwwwwwwrrWgqk
.kowwwwwwwwwWqk.
.kqwwwwkkwWWgqk.
..kqqWWWWWggqk..
...kkqqqqqqkk...
.....kkkkkk.....`,
    swap: `
................
....kk..........
...kTTk....kkkk.
..kTttTk...kOok.
.kTttttTk..kOok.
kTttttttTk.kOok.
kkkkttkkkk.kOok.
...kttk....kOok.
...kttk....kook.
...kttk.kkkkookk
...kttk.kOoooooq
...kttk..kOoooqk
...kddk...kooqk.
...kkkk....kqk..
............k...
................`,
    butter: `
................
................
.....kkkkkkkkkk.
....kYYYYYYYYYYk
...kYYYYYYYYYYak
..kYYYYYYYYYYyak
.kYYYYkYYYYYyyak
kkkkkkkkkkkkyyak
kyyyykyyyyykyyak
kyyyykyyyyykyakk
kyyyykyyyyykakWk
kaaaakaaaaakkWWk
kkkkkkkkkkkkWWWk
kWWWWWWWWWWWWWgk
.kggggggggggggk.
..kkkkkkkkkkkk..`,
    ruler: `
................
...........kkk..
..........kYyyk.
.........kYyyyak
........kYkyyyak
.......kYyykyak.
......kYkyyyak..
.....kYyykyak...
....kYkyyyak....
...kYyykyak.....
..kYkyyyak......
.kYyykyak.......
.kyyyyak........
..kyyak.........
...kkk..........
................`,
    weight: `
......kkkk......
.....kWggsk.....
.....kgkksk.....
.....kgkksk.....
....kkkkkkkk....
...kggggggssk...
..kWgggggggssk..
..kWggkgkggssk..
.kWgggkkggggssk.
.kWgggkkggggssk.
.kWgggkgkgggssk.
kWggggggggggsssk
kWggggggggggsssk
kgssssssssssSSSk
kSSSSSSSSSSSSSSk
.kkkkkkkkkkkkkk.`,
    temp: `
......kkkk......
.....kwWWgk.....
.....kwSSgkkk...
.....kwSSgk.....
.....kwSSgkk....
.....kwRrgk.....
.....kwRrgkkk...
.....kwRrgk.....
.....kwRrgkk....
.....kwRrgk.....
....kwkRrkgk....
...kwkRRrrkgk...
...kwRwRrrugk...
...kwRRrrrugk...
....kgkuuukk....
.....kkkkkk.....`,
    speed: `
................
......kkkkk.....
.....kBBBbBk....
....kBwkBBbpk...
...kBwBkBBBbpk..
.kkkkkkkkkkkkkk.
kRRRRRRRRRRRRRrk
kYrrrrrrrrrrrryk
krrrkkkrrkkkrrrk
kuukgggkkgggkuuk
kkkkgwgkkgwgkkk.
...kgggkkgggk...
....kkk..kkk....
................
................
................`,
    area: `
................
kkkkkkkkkkkkkkkk
kEEEEEEkTTTTTTTk
kEeeeeekTttttttk
kEeeeeekTttttttk
kEeefefkTttttddk
kEfefefkTdtdtddk
kkkkkkkkTtttttdk
kOOOOOOkkkkkkkkk
kOoooookBBBBBBBk
kOoooookBbbbbbbk
kOoqoqokBbbbpbpk
kOqoqoqkBpbpbppk
kOqqqqqkBppppppk
kkkkkkkkkkkkkkkk
................`,
    cube: `
.......kk.......
.....kkBBkk.....
...kkBwBBBBkk...
.kkBwBBBBBBBBkk.
kBBBBBBBBBBBBBpk
kbbkkBBBBBBkkppk
kbbbbkkBBkkppppk
kbwbbbbkkppppppk
kbwbbbbbkppppppk
kbbbbbbbkppppppk
kbbbbbbbkppppppk
kbbbbbbbkpppppkk
.kkbbbbbkpppkk..
...kkbbbkpkk....
.....kkbkk......
.......kk.......`,
    glass: `
.kkkkkkkkkkkkkk.
.kNNNNNNNnnnnmk.
.kkkkkkkkkkkkkk.
..kwB......Bgk..
..kwByyyyyyBgk..
...kwYyyyyagk...
....kwYyyagk....
.....kwyagk.....
.....kwy.gk.....
....kwByBBgk....
...kwBByBBBgk...
..kwBBByYBBBgk..
..kwBYyyyyaBgk..
.kkkkkkkkkkkkkk.
.kNNNNNNNnnnnmk.
.kkkkkkkkkkkkkk.`,
    fuel: `
................
.kkkkkkkkk......
kRRRRRRRrrk.kk..
kRkkkkkkkrkkrrk.
kRkBBBBbkrk.krrk
kRkBBbbbkrkkkkrk
kRkkkkkkkrkrkkrk
kRrrrrrrrukkrkrk
kRrrwwwrruk.krrk
kRrrwrrrruk.krrk
kRrrwwrrruk.krrk
kRrrwrrrrukkkrk.
kRrrwrrrrukrrrk.
kruuuuuuuuk.kk..
kkkkkkkkkkkk....
kSSSSSSSSSSk....`,
    disk: `
kkkkkkkkkkkkkkk.
kBbkWWWWWWkkkbpk
kBbkWWWWWWkBkbpk
kBbkWWWWWWkBkbpk
kBbkggggggkkkbpk
kBbbkkkkkkkbbbpk
kBbbbbbbbbbbbbpk
kBbkkkkkkkkkkbpk
kBbkwwwwwwwwkbpk
kBbkwrrrrrrwkbpk
kBbkwwwwwwwwkbpk
kBbkwggggggwkbpk
kBbkwwwwwwwwkbpk
kBbkwggggwwwkppk
kppkWWWWWWWWkppk
kkkkkkkkkkkkkkkk`,
    bolt: `
........kkkkkkk.
.......kYYYYyk..
......kYYYyyk...
.....kYYYyyk....
....kYYYyyk.....
...kYYYyyykkkk..
..kYYYyyyyyyk...
..kkkkkYyyyk....
.....kYyyyk.....
.....kYyyk......
....kYyyk.......
....kyyk........
...kyak.........
...kak..........
...kk...........
................`,
    gauge: `
.....kkkkkk.....
...kkWWWWggkk...
..kWgwwwwwwgsk..
.kWwwwwwwwwwwsk.
.kgwewwwwwwrwsk.
kWweewwwwwrrwwsk
kgweewwwwkwrrwsk
kgwewwwwkkwwrwsk
kgwwwwwkkwwwwwsk
kgwwwwkkwwwwwwsk
kgwwwwwwwwwwwwsk
.kgwwskkkkkswsk.
.ksgwwwwwwwwssk.
..kssggggggssk..
...kkkNnnmkkk...
.....kkkkkk.....`,
    angle: `
................
..............k.
.............kOk
............kOok
..........kkOok.
.........kOook..
........kOook...
.......kOookk...
......kOookTk...
.....kOook.kTk..
....kOook..kTk..
...kOook....kTk.
..kOoookkkkkkkkk
.kOoooooooooooqk
.kqqqqqqqqqqqqqk
..kkkkkkkkkkkkk.`,
    alarm: `
..kk........kk
.kRrk.kkkk.kRrk
kRrukkOOookkrruk
krukOowwwwoqkruk
.kkOwwwkwwwwqkk
..kowwwkwwwWqk
.kOwwwwkwwwwWqk
.kowwwwkkkkwWqk
.kowwwwwwwwwWqk
.kowwwwwwwwwWqk
..kowwwwwwwWqk
..kqowwwwwWqqk
...kqqWWWqqqk
..kSkkqqqqkkSk
..kSk.kkkk.kSk
...k........k`,
    moon: `
.....kkkkk
...kkYYYYYk
..kYYYyyakk
.kYYyyakk
.kYyyak...k
kYYyyak..kwk
kYyyyak...k
kYyyyak
kYyayyak.....k
kYyyyyyakk..kak
.kYyyyyyyakkyak
.kyyyayyyyyyyak
..kyyyyyyyyyak
...kkayyyaaakk
.....kkkkkkk`,
    gear: `
......kkkk
..kk.kWggk.kk
.kWgkkWggkkgsk
.kgggggggggssk
..kggWWWgggsk
.kkgWgkkgggskk
kWggWk..kggsgsk
kWggWk..kggsgsk
kgggWk..kggsssk
.kkgggkkggsskk
..kgggggggssk
.kgggggggssssk
.kgskkgsskkssk
..kk.kgssk.kk
......kkkk`,
    tomato: `
.......k
......kek.kk
...kkkkekkeek
..keeeeeeeefk
.kkfeEeeeffkkk
kRRrffeeffrrrrk
kRRRrrffrrrrruuk
kRRrrrrrrrrrruuk
kRrrrrrrrrrrruuk
krrrrrrrrrrrruuk
krrrrrrrrrrruuuk
.krrrrrrrrruuuk
.kurrrrrruuuuuk
..kuuuuuuuuuuk
...kkkuuuukkk
......kkkk`,
    bed: `


kk
kNk
knk.kkkk
knkkwwWgkkkkkkk
knkwwwWgBBBBBBbk
knkkkkkkBbbbbbpk
knBBBBBBbbbbbbpk
knBbbbbbbbbbbppk
knbbbbbbbbbppppk
knnnnnnnnnnnnnmk
kmmmmmmmmmmmmmmk
kmkkkkkkkkkkkkmk
kmk..........kmk
kk............kk`,
    globe: `
.....kkkkkk
...kkBBeeBbkk
..kBBeEeeeBbbk
.kBBeEeeeeebbbk
.kBeeeeeefbeebk
kBBeeeefbbeeebpk
kBbbeefbbbbeebpk
kBbbbeebbbbbfbpk
kbbbeeeebbbbbbpk
kbbbeeeeefbbbppk
kbbbbeeeefbbbppk
.kbbbeeefbbbppk
.kbbbeefbbbpppk
..kpbbfbbppppk
...kkpppppkk
.....kkkkkk`,
    bell: `
.......kk
......kYYk
.....kkyykk
....kYYyyyak
...kYYyyyyyak
...kYyyyyyyak
...kYyyyyyyak
..kYYyyyyyyyak
..kYyyyyyyyyak
..kYyyyyyyyyak
.kYYyyyyyyyyyak
kYYyyyyyyyyyyyak
kaaaaaaaaaaaaaak
.kkkkkkyakkkkkk
......kaak
.......kk`,
    watch: `
......kkkk
......kggk..kk
....kkkkkkkkWsk
...kWWggggskksk
..kWwwwwwwwgskk
.kWwwwwrwwwwgsk
.kgwwwwrwwwwgsk
kWwwwwwrwwwwwgsk
kgwwwwwrwwwwwgsk
kgwwwwwkkwwwwgsk
kgwwwwwwwwwwwgsk
.kgwwwwwwwwwgsk
.ksgwwwwwwwggsk
..kssgggggggsk
...kksssssskk
.....kkkkkk`,
    cal: `
...kk......kk
..kWgk....kWgk
kkkWgkkkkkkWgkkk
kRRRrrrrrrrrrruk
kRrrrrrrrrrrrruk
kkkkkkkkkkkkkkkk
kwwwwwwwwwwwwwWk
kwbbwbbwbbwbbwWk
kwbbwbbwbbwbbwWk
kwwwwwwwwwwwwwWk
kwbbwbbwrrwbbwWk
kwbbwbbwrrwbbwWk
kwwwwwwwwwwwwwgk
kWWWWWWWWWWWWggk
kkkkkkkkkkkkkkkk`,
    loco: `

.kk.....kkkkkkk
kggk....kOOOOok
.kk.kk..kOkkkqk
...kWgk.kOkBkqk
.kkkggkkkOkkkqk
kSSSSSSSSOooooqk
kSgSSSSSSkooooqk
kSSSSSSSSkooooqk
krrrrrrrrrrrrrrk
kkkkkkkkkkkkkkkk
.kgsk.kgskkkgsk
kgSSskgSSskgSSsk
ksSSSksSSSksSSSk
.kssk.kssk.kssk
..kk...kk...kk`,
    phone: `
...kkkkkkkkkk
..kWggggggggsk
..kgkkkkkkkksk
..kgkBBBBBbksk
..kgkBwBBBbksk
..kgkBBBBbbksk
..kgkBBBbbbksk
..kgkBBbbbbksk
..kgkBbbbbpksk
..kgkbbbbppksk
..kgkbbbpppksk
..kgkkkkkkkksk
..kgggwwgggssk
..kggssssssssk
...kkkkkkkkkk`,
    card: `


.kkkkkkkkkkkkkk
kOOOOOOOOOOOOOok
kOooooooooooooqk
kkkkkkkkkkkkkkkk
kSSSSSSSSSSSSSSk
kkkkkkkkkkkkkkkk
kOooooooooooooqk
kOoYYyooooooooqk
kOoYyaooooowwoqk
kOoyaaoooowwwoqk
kqqqqqqqqqqqqqqk
.kkkkkkkkkkkkkk`,
    ticket: `


.kkkkkkkkkkkkkk
kYYYYYYkYYYYYYyk
kYyyyyykyyyyyyak
.kyyrryyyyryyak
..kyrrykyrrryak
..kyrryyyyryyak
..kyrrykyyyyyak
.kyyrryyyrrryak
kyyyyyykyyyyyyak
kaaaaaakaaaaaaak
.kkkkkkkkkkkkkk`,
    cart: `
kkk
kggkk
.kkgk
...kgkkkkkkkkkkk
...kgkeYrkBbNnok
...kggkkkkkkkkgk
...kkgWgWgWgWgsk
....kgggggggggsk
....kkgWgWgWgsk
.....kggggggssk
.....kkssssskk
......kkkkkk
.....kgskkkgsk
.....kSSk.kSSk
......kk...kk`,
    burger: `

....kkkkkkkk
..kkNNYNNNYNkk
.kNYNNNNYNNNNnk
kNNNNYNNNNNYNNnk
kNNNNNNNNNNNNnnk
kEeEEeeEEeeEEefk
kkyyyykyyyyykyyk
kmmmmmmmmmmmmmmk
kmnmmmnmmmnmmmmk
krrRrrrrRrrrrruk
kNNNNNNNNNNNNnnk
kNNNNNNNNNNNnnnk
.knnnnnnnnnnnnk
..kkkkkkkkkkkk`,
    bag: `
.....kkkkkk
....kk....kk
....k......k
..kkkkkkkkkkkk
.kTTTTTTTTTTTtk
.kTtkttttttkttdk
.kTtkttttttkttdk
.kTtttttttttttdk
.kTttttwwtttttdk
.kTttttwwtttttdk
.kttttttttttttdk
.kttttttttttttdk
.ktttttttttttddk
.kddddddddddddk
..kkkkkkkkkkkk`,
    receipt: `
.kkkkkkkkkkkk
.kwwwwwwwwwWk
.kwssssswwwWk
.kwwwwwwwwwWk
.kwggggwwssWk
.kwwwwwwwwwWk
.kwgggwwwssWk
.kwwwwwwwwwWk
.kwggggwwssWk
.kwwwwwwwwwWk
.kwkkkkkkkkWk
.kwwwwwwwwwWk
.kweeewweeeWk
.kwwwwwwwwwWk
.kwkWkWkWkWkk
..k.k.k.k.k`,
    pad: `


....kk....kk
..kkBBkkkkBbkk
.kBBBBBBBBBBbbk
kBBwBBBBBBBybbpk
kBwwwBkkkkryebpk
kBBwBBBBBBBobbpk
kBbbbbbbbbbbbbpk
kBbbSSbbbbSSbbpk
kbbbSSbkkbSSbppk
kbbbbkk..kkbpppk
kbbkk......kkppk
.kk..........kk`,
    pill: `


........kkkkk
.......kRRRRrk
......kRwRrrruk
.....kRwRrrrruk
....kRRRrrrrruk
...kwwRrrrrruk
..kwwwwRrrruk
.kwwwwwwRruk
.kwwwwwwwgk
kwwwwwwWgk
kwwwwwWgk
kWwwwWgk
.kWWggk
..kkkk`,
    plane: `
...........kkkk
..........kwwWk
.kkk.....kwwWgk
kwwWkk..kwwWgk
.kwwWWkkwwWgk
..kwwwwwwWgk
...kkwwwwWk
.....kwwwWWk
.kk.kwwWkwwWk
kBbkwwWgkkwwWk
.kbbwWgk..kwwWk
..kkbgk....kwwk
...kbbk.....kkk
...kbpk
....kk`,
    box: `

.....kkkkkk
...kkNNYYNNkk
.kkNNNNYYNNNNkk
kNNNNNYYyNNNNNnk
kknNNYYyNNNNnnkk
kNkknYyNNNnkkmmk
kNNNkkyannkmmmmk
kNNNNNkkkmmmmmmk
kNNNNNNkmmmmmmmk
kNwwNNNkmmmmmmmk
knNNNNNkmmmmmmmk
.kknNNNkmmmmmkk
...kknNkmmmkk
.....kkkkkk`,
    coins: `

.....kkkkkk
...kkYYYYyykk
..kYYyyyyyyyak
..kYyyYYyayyak
..kkaayyyyaakk
..kYkkkkkkkkak
..kyyyyyyyyyak
.kkkaaaaaaakkk
kYYYkkkkkkkYYyk
kYyyyyyakYyyyyak
kkaaaaakkkaaaakk
kYkkkkkkYkkkkkak
kyyyyyyakyyyyyak
.kaaaaakkaaaaak
..kkkkk..kkkkk`,
    bus: `

.kkkkkkkkkkkkkk
kOOOOOOOOOOOOOok
kOkkkkkkkkkkkkok
kOkBBkBBkBBkBBok
kOkBbkBbkBbkBbok
kOkkkkkkkkkkkkok
kooooooooooooook
kwwwwwwwwwwwwwWk
koooooooooooooyk
kqqqqqqqqqqqqqqk
kkkgskkkkkkgskkk
..kSSk....kSSk
...kk......kk`,
    loop: `

.........kk
........kTk
...kkkkkkTTk
..kTTTTTTTTTk
.kTttttttTTk.kk
.kTtkkkkkTk.kBbk
.kttk...kk..kBbk
.kdk.kk....kBbk
..k.kBk....kBbk
...kBBkkkkkkBbk
..kBBBBBBBBBbpk
...kbbbbbbbbpk
....kbbkkkkkk
.....kbk
......kk`,
    bank: `
.......kk
.....kkwwkk
...kkwwwWWgkk
.kkwwwwyyWWWgkk
kwwwwwwyyWWWWWgk
kkkkkkkkkkkkkkkk
.kwWkkwWkkwWkk
.kwWk.kwWk.kwWk
.kwWk.kwWk.kwWk
.kwWk.kwWk.kwWk
.kwWk.kwWk.kwWk
.kwgk.kwgk.kwgk
kkkkkkkkkkkkkkkk
kwwwwwWWWWWWgggk
kkkkkkkkkkkkkkkk`,
    mail: `


kkkkkkkkkkkkkkkk
kwwwwwwwwwwwwwWk
kkwwwwwwwwwwwWkk
kwkkwwwwwwwwkkWk
kwwwkkwwwwkkwWWk
kwwwwwkkkkwwwWWk
kwwwwkwrrwkwwWWk
kwwwkwwrrwwkwWgk
kwwkwwwwwwwwkWgk
kwkwwwwwwwWWWkgk
kkWWWWWWWWWggggk
kkkkkkkkkkkkkkkk`,
    spark: `
......kk
......kYk
.....kYYk...k
.....kYyk..kwk
....kYYyk.kwwwk
.kkkYYyyakkkwk
kYYYYyyyyyak.k
.kkyyyyyyakk
...kkyyakk
..k..kyak
.kwk.kyk
kwwwkkyk
.kwk..k
..k`,
    trash: `
......kkkk
..kkkkkggkkkkk
.kWWggggggggssk
.kkkkkkkkkkkkkk
..kWgggggggssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgkgkgkgssk
..kWgggggggssk
...ksssssssSk
....kkkkkkkk`,
    inbox: `

...kkkkkkkkkk
..kBbbbbbbbbpk
..kBkkkkkkkkpk
.kBbkwwwwwWkbpk
.kBbkwggggWkbpk
kBbbkwwwwwWkbbpk
kBbbkwgggwWkbbpk
kkkkkkwwwwkkkkkk
kBBBBbkkkkbbbbpk
kBbbbbbbbbbbbbpk
kBbbbbbbbbbbbbpk
kbbbbbbbbbbbbppk
kppppppppppppppk
.kkkkkkkkkkkkkk`,
    star: `
.......kk
......kYYk
......kYYk
.....kYYyyk
.kkkkkYYyykkkkk
kYYYYYYyyyyyyyak
.kYYyyyyyyyyyak
..kkyyyyyyyyak
...kyyyyyyyak
...kYyyyyyyak
..kYyyyaayyyak
..kYyakkkkayak
.kYakk....kkaak
.kkk........kkk`,
    tag: `

..kkkkkkkk
.kEEEEEEEek
kEekkeeeeeek
kEkwwkeeeeeek
kEkwwkeeeeeeek
kEekkeeeeeeeeek
.kEeeeeeeeeeeefk
..kEeeeeeeeeefk
...kEeeeeeeefk
....kEeeeeefk
.....keeeefk
......keefk
.......kfk
........k`,
    clip: `
.......kkkk
......kWggsk
.....kWkkkgsk
....kWk.kkkgsk
...kWk.kWgkkgk
..kWk.kWkgskgk
.kWk.kWkkgkkgk
.kgk.kgk.kkgk
.kgk.kgkkkgk
.kgk.ksgggk
.ksgk.kkkkk
..ksgkkkgk
...ksgggk
....kkkk`,
    news: `

.kkkkkkkkkkkk
.kwwwwwwwwwWkkk
.kwkkkkkkkwWkgk
.kwwwwwwwwwWkgk
.kwBBBwgggwWkgk
.kwBbpwwwwwWkgk
.kwbppwgggwWkgk
.kwwwwwwwwwWkgk
.kwggggggggWkgk
.kwwwwwwwwwWkgk
.kwgggggwwwWkgk
.kwWWWWWWWWWksk
..kkkkkkkkkkkk`,
    pencil: `
...........kkk
..........kRrrk
.........kWRrruk
........kYgWrruk
.......kYyyggrk
......kYyyyagk
.....kYyyyaak
....kYyyyaak
...kYyyyaak
..kYyyyaak
.kNyyyaak
.kNNyaak
kNNNnak
kSNnnk
kSSkk
kkk`,
    lens: `
....kkkkk
..kkWggggkk
.kWgBBBBBgsk
.kgBwwBBBbsk
kWBwBBBBBbbsk
kgBwBBBBBbbsk
kgBBBBBBbbbsk
kgBBBBBbbbbsk
.kgBBBbbbbsk
.ksbbbbbbssk
..kksssssknnk
....kkkkkkNnnk
...........kNnnk
............kNnk
.............kk`,
    money: `

kkkkkkkkkkkkkkkk
kEEEEEEEEEEEEEek
kEfffffffffffffk
kEfeeeeEEeeeeffk
kEfeeEEwwEeeefek
kEfeeEwffeeeeffk
kEfeeeewweeeefek
kEfeeeeffweeeffk
kEfeeeewwEeeefek
kEfeeeeeeeeeeffk
kEffffffffffffek
keeeeeeeeeeeeefk
kkkkkkkkkkkkkkkk`,
    warn: `
.......kk
......kYyk
......kYyk
.....kYyyyk
.....kYkkyk
....kYykkyyk
....kYykkyyk
...kYyykkyyyk
...kYyykkyyyk
..kYyyykkyyyyk
..kYyyyyyyyyyk
.kYyyyykkyyyyak
.kYyyyykkyyyyak
kYyyyyyyyyyyyyak
kaaaaaaaaaaaaaak
kkkkkkkkkkkkkkkk`,
    chat: `

..kkkkkkkkkkk
.kwwwwwwwwwwWk
kwwwwwwwwwwwwWk
kwwkkwkkwkkwwWgk
kwwkkwkkwkkwwWgk
kwwwwwwwwwwwwWgk
kwwwwwwwwwwwWWgk
.kWWWWWWWWWWWgk
..kkkkWWgkkkkk
.....kWgk
....kWgk
....kkk`,
    people: `

....kkkk
...kNNNNk.kkk
...kNNNnkkNNNk
...kNNNnkkNNnk
....kNnk..kNnk
..kkkkkkk.kkkk
.kBBBBBbbkOOook
kBBbbbbbbpkOooqk
kBbbbbbbbpkoooqk
kBbbbbbbbpkoooqk
kbbbbbbbppkooqqk
kppppppppppkqqqk
kkkkkkkkkkkkkkkk`,
    target: `
.....kkkkkk
...kkRRrrrrkk
..kRrwwwwwwruk
.kRwwwrrrrwwwuk
.krwwrrwwrrwwuk
kRwwrwwwwwwrwwuk
krwrrwwrrwwrrwuk
krwrwwrRrrwwrwuk
krwrwwrrrrwwrwuk
krwrrwwrrwwrrwuk
krwwrwwwwwwrwwuk
.krwwrrwwrrwwuk
.krwwwrrrrwwwuk
..kuuwwwwwwuuk
...kkuuuuuukk
.....kkkkkk`,
    cloud: `


......kkkk
....kkwwwwkk
...kwwwwwwwWk
..kwwwwwwwwwWkk
.kkwwwwwwwwwwwWk
kwwwwwwwwwwwwwWk
kwwwwwwwwwwwwWgk
kWwwwwwwwwwwWWgk
.kWWWWWWWWWWggk
..kkkkkkkkkkkk`,
    robot: `
.......kk
......kRrk
.......kk
..kkkkkggkkkkk
.kBBBBBBBBBBBbk
.kBkkkkkkkkkkbpk
kkBkTTkkkTTkkbkk
gkBkTtkkkTtkkbkg
gkBkkkkkkkkkkbkg
kkBkkwkwkwkkkbkk
.kBkkkkkkkkkkbpk
.kbbbbbbbbbbbppk
..kkkkkkkkkkkkk
...kWgk..kWgk
...kkkk..kkkk`,
    cake: `
....kk....kk
...kYyk..kYyk
....kk....kk
...kwrk..kwbk
...krwk..kbwk
.kkkkkkkkkkkkkk
kRRRRRRRRRRRRRrk
kRwRRwRRwRRwRRrk
kwNwwNwwNwwNwNnk
kNNNNNNNNNNNNNnk
kwwwwwwwwwwwwwWk
kNNNNNNNNNNNNnnk
kNNNNNNNNNNNnnnk
kkkkkkkkkkkkkkkk
.kggggggggggggk
..kkkkkkkkkkkk`,
    party: `
......k..k...k
.k..kRk.kYk.kBk
kEk..k...k...k
.k....kkk....kk
.....kYyyk..kRk
...kkkyYyyk..k
...kTkkyyyyk
..kTtOkkyyak.k
..ktOoRkkyakkEk
.kTOoRrkkkk..k
.ktoRrbbk
kTORrbbk..kk
ktorbbkk.kYk
kTRbkk....k
kbkk
kk`
  };
  // Math symbols missing from Press Start 2P, on the same 8×8 cell with 1px of breathing room.
  const GLYPHS = {
    root: ['...#####', '...#....', '...#....', '#..#....', '##.#....', '.###....', '..##....', '........'],
    pi: ['........', '#######.', '#######.', '.##.##..', '.##.##..', '.##.###.', '##...##.', '........'],
    minus: ['........', '........', '........', '.######.', '.######.', '........', '........', '........'],
    sum: ['#######.', '##...##.', '.##.....', '..##....', '.##.....', '##...##.', '#######.', '........'],
    delta: ['...#....', '..###...', '..#.#...', '.##.##..', '.#...#..', '##...##.', '#######.', '........'],
    sigma: ['........', '.######.', '##.##...', '##..##..', '##..##..', '##..##..', '.####...', '........'],
    xbar: ['.#####..', '........', '##...##.', '.##.##..', '..###...', '.##.##..', '##...##.', '........'],
    down: ['........', '........', '##...##.', '.##.##..', '..###...', '...#....', '........', '........'],
    up: ['........', '........', '...#....', '..###...', '.##.##..', '##...##.', '........', '........'],
    close: ['##...##.', '###.###.', '.#####..', '..###...', '.#####..', '###.###.', '##...##.', '........'],
    play: ['.##.....', '.####...', '.######.', '.#######', '.######.', '.####...', '.##.....', '........'],
    back: ['.....##.', '...####.', '.######.', '#######.', '.######.', '...####.', '.....##.', '........'],
    pause: ['........', '.##.##..', '.##.##..', '.##.##..', '.##.##..', '.##.##..', '.##.##..', '........'],
    check: ['.......#', '......##', '.....##.', '#...##..', '##.##...', '.###....', '..#.....', '........'],
    menu: ['........', '#######.', '........', '#######.', '........', '#######.', '........', '........'],
    pen: ['.....##.', '....###.', '...###..', '..###...', '.###....', '###.....', '##......', '........'],
    turn: ['..###..#', '.#...###', '#....###', '#.......', '#......#', '.#....#.', '..####..', '........'],
    upload: ['...#....', '..###...', '.#####..', '...#....', '...#....', '........', '#######.', '........'],
    download: ['...#....', '...#....', '.#####..', '..###...', '...#....', '........', '#######.', '........'],
    plus: ['........', '...##...', '...##...', '.######.', '.######.', '...##...', '...##...', '........']
  };
  // Runs of same-coloured pixels become one path per colour, so a sprite is a handful of nodes.
  function paths(rows, fill){
    const d = {};
    rows.forEach((row, y) => { for (let x = 0; x < row.length;){ const c = row[x]; let n = 1; while (row[x + n] === c) n++; if (c !== '.') d[c] = (d[c] || '') + `M${x} ${y}h${n}v1h-${n}z`; x += n; } });
    return Object.entries(d).map(([c, p]) => `<path style="fill:${fill(c)}" d="${p}"/>`).join('');
  }
  const cache = {};
  const icon = n => cache[n] ||= `<svg class="spr" viewBox="0 0 16 16" aria-hidden="true">${paths(ICONS[n].slice(1).split('\n'), c => INKS[c])}</svg>`;
  const glyph = n => cache['g' + n] ||= `<svg class="gl" viewBox="0 0 8 8" aria-hidden="true">${paths(GLYPHS[n], () => 'currentColor')}</svg>`;

  /* ---------- emoji → sprites ---------- */
  const EMO = { calc: '🧮', graph: '📈', pan: '🍳🍝', bars: '📊', palette: '🎨', clock: '🕰🕘', butter: '🧈', ruler: '📏', temp: '🌡', speed: '🚗', cube: '🧊', glass: '⏳⌛', fuel: '⛽', disk: '💾', bolt: '⚡',
    alarm: '⏰', moon: '🌙', gear: '⚙', tomato: '🍅', bed: '🛏', globe: '🌍', bell: '🔔', watch: '⏱', cal: '📅', loco: '🚂', phone: '📱📲📳', card: '💳', ticket: '🎟', cart: '🛒', burger: '🍔', bag: '🛍', receipt: '🧾', pad: '🎮', pill: '💊',
    plane: '✈', box: '📦🗃', coins: '💰', bus: '🚌', loop: '🔁♻', bank: '🏦', mail: '✉📧📬', spark: '✨', trash: '🗑', inbox: '📥', star: '⭐★', tag: '🏷', clip: '📎', news: '📰', pencil: '📝', lens: '🔍🔎', money: '💸', warn: '⚠', chat: '💬', people: '👥👤',
    target: '🎯', cloud: '☁', robot: '🤖', cake: '🎂', party: '🎉' };
  const SYM = { close: '✕✖❌', play: '▶', back: '◀', pause: '❚⏸', check: '✓✔✅', menu: '☰', pen: '✎', turn: '↻', upload: '⬆', download: '⬇', plus: '➕＋' };
  const LOOK = {};
  for (const [n, cs] of Object.entries(EMO)) for (const c of cs) LOOK[c] = () => icon(n).replace('class="spr"', 'class="spr em"');
  for (const [n, cs] of Object.entries(SYM)) for (const c of cs) LOOK[c] = () => glyph(n);
  LOOK['☆'] = () => icon('star').replace('class="spr"', 'class="spr em off"');
  const RE = /(?![©®™↔↕])(?:\p{Extended_Pictographic}|[↻✕▶◀★☆✓☰✎❚＋])\uFE0F?(?:\u200D\p{Extended_Pictographic}\uFE0F?)*/gu;
  // No drawing for this one: shrink the phone's own emoji to 16×16, flatten its colours and outline it.
  function pixelate(e){
    const big = canvas(64, 64), a = big.getContext('2d', { willReadFrequently: true }); a.font = '50px "Noto Color Emoji","Apple Color Emoji","Segoe UI Emoji",sans-serif'; a.textAlign = 'center'; a.textBaseline = 'middle'; a.fillText(e, 32, 35);
    const d = a.getImageData(0, 0, 64, 64).data, cv = canvas(16, 16), g = cv.getContext('2d'), on = new Uint8Array(256);
    for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++){
      let r = 0, gr = 0, b = 0, n = 0;
      for (let j = 0; j < 4; j++) for (let i = 0; i < 4; i++){ const k = ((y * 4 + j) * 64 + x * 4 + i) * 4; if (d[k + 3] > 100){ r += d[k]; gr += d[k + 1]; b += d[k + 2]; n++; } }
      if (n < 8) continue;
      on[y * 16 + x] = 1; const q = c => Math.min(255, Math.round(c / n / 36) * 36); g.fillStyle = `rgb(${q(r)},${q(gr)},${q(b)})`; g.fillRect(x, y, 1, 1);
    }
    g.fillStyle = INKS.k;
    for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) if (!on[y * 16 + x] && ((x && on[y * 16 + x - 1]) || (x < 15 && on[y * 16 + x + 1]) || (y && on[y * 16 + x - 16]) || (y < 15 && on[y * 16 + x + 16]))) g.fillRect(x, y, 1, 1);
    return `<img class="spr em" alt="" src="${cv.toDataURL()}">`;
  }
  const art = e => { const base = e.replace(/\uFE0F/g, ''); return LOOK[base] ? LOOK[base]() : cache['e' + base] ||= pixelate(e); };
  const SKIP = 'script,style,svg,option,select,textarea,input,title,datalist,iframe,[contenteditable]' + (cfg.keep ? ',' + cfg.keep : '');
  function swap(node){
    if (node.nodeType === 3){
      RE.lastIndex = 0;
      if (!RE.test(node.data) || !node.parentElement) return;
      if (node.parentElement.matches('option[value]')){ const t = node.data.replace(RE, '').trim(); if (t) node.data = t; return; } // native menus can't show sprites
      if (node.parentElement.closest(SKIP)) return;
      const t = document.createElement('template');
      t.innerHTML = node.data.replace(/[&<>]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c])).replace(RE, art);
      node.replaceWith(t.content);
    } else if (node.nodeType === 1 && !node.matches('script,style,svg')){
      const w = document.createTreeWalker(node, NodeFilter.SHOW_TEXT), list = []; while (w.nextNode()) list.push(w.currentNode);
      list.forEach(swap);
    }
  }
  if ('emoji' in cfg){
    const watch = () => { swap(document.body); new MutationObserver(ms => ms.forEach(m => m.type === 'characterData' ? swap(m.target) : m.addedNodes.forEach(swap))).observe(document.body, { childList: true, subtree: true, characterData: true }); };
    document.readyState === 'loading' ? document.addEventListener('DOMContentLoaded', watch) : watch();
  }

  /* ---------- keycaps & frames: 24×24 nine-slice sprites ---------- */
  const BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]];
  const canvas = (w, h) => Object.assign(document.createElement('canvas'), { width: w, height: h });
  // Distance outside a rounded pixel corner of radius r (stepped, not anti-aliased).
  const inside = (x, y, w, h, r) => { const dx = Math.max(r - x - .5, x + .5 - (w - r), 0), dy = Math.max(r - y - .5, y + .5 - (h - r), 0); return dx * dx + dy * dy <= r * r + .3; };
  function cap(c, down){
    const S = 24, cv = canvas(S, S), g = cv.getContext('2d'), lip = down ? 1 : 4, top = down ? 3 : 0;
    const lit = mix(c, '#ffffff', .42), hi = mix(c, '#ffffff', .2), lo = mix(c, '#05051a', .2), side = mix(c, '#05051a', .5), foot = mix(c, '#05051a', .68), rim = mix(c, '#05051a', .84);
    const dot = (x, y, col) => { g.fillStyle = col; g.fillRect(x, y, 1, 1); };
    for (let y = 0; y < S; y++) for (let x = 0; x < S; x++){
      if (y < top || !inside(x, y - top, S, S - top, 4)) continue;
      const fx = x - 1, fy = y - top - 1, fw = S - 2, fh = S - top - 2 - lip;             // the face, inside the rim
      if (!inside(fx, fy, fw, fh + lip, 3) || fx < 0 || fy < 0 || fx >= fw || fy >= fh + lip){ dot(x, y, rim); continue; }
      if (fy >= fh || !inside(fx, fy, fw, fh, 3)){ dot(x, y, fy >= fh + lip - 1 ? foot : side); continue; } // front wall of the key
      if (fy === 0 || !inside(fx, fy - 1, fw, fh, 3)){ dot(x, y, lit); continue; }           // lit top edge
      if (fx === 0){ dot(x, y, hi); continue; }
      if (fx === fw - 1 || fy === fh - 1){ dot(x, y, lo); continue; }
      const t = fy / 7, b = BAYER[y & 3][x & 3] / 16;                                          // dithered sheen falling off from the top
      dot(x, y, t < 1 && 1 - t > b + .08 ? hi : fy >= fh - 4 && (fy - fh + 5) / 6 > b ? lo : c);
    }
    if (!down){ dot(3, 3, '#ffffff'); dot(4, 3, '#ffffff'); dot(3, 4, '#ffffff'); }              // glint
    return cv.toDataURL();
  }
  // Card frame: bevelled metal with a rivet in each corner.
  function frame(panel, line){
    const S = 24, cv = canvas(S, S), g = cv.getContext('2d'), box = (i, c) => { g.fillStyle = c; g.fillRect(i, i, S - 2 * i, S - 2 * i); };
    const hi = mix(line, '#ffffff', .28), lo = mix(line, '#05051a', .45);
    box(0, mix(panel, '#05051a', .75)); box(1, lo); g.fillStyle = hi; g.fillRect(1, 1, S - 3, 1); g.fillRect(1, 1, 1, S - 3);
    box(2, line); box(3, line); box(4, mix(panel, '#05051a', .55)); box(5, panel);
    g.fillStyle = panel; g.fillRect(5, 5, S - 10, S - 10);
    [[0, 0], [S - 1, 0], [0, S - 1], [S - 1, S - 1]].forEach(([x, y]) => g.clearRect(x, y, 1, 1));
    [[2, 2], [S - 4, 2], [2, S - 4], [S - 4, S - 4]].forEach(([x, y]) => { g.fillStyle = lo; g.fillRect(x, y, 2, 2); g.fillStyle = '#ffffff'; g.fillRect(x, y, 1, 1); });
    return cv.toDataURL();
  }
  // LCD bezel: thick plastic rim, then glass sunk below it, shaded from the top-left.
  function bezel(key, lcd){
    const S = 32, cv = canvas(S, S), g = cv.getContext('2d'), box = (i, c) => { g.fillStyle = c; g.fillRect(i, i, S - 2 * i, S - 2 * i); };
    box(0, mix(key, '#05051a', .8)); box(1, mix(key, '#05051a', .35)); g.fillStyle = mix(key, '#ffffff', .3); g.fillRect(1, 1, S - 3, 1); g.fillRect(1, 1, 1, S - 3);
    box(2, key); box(5, mix(key, '#05051a', .8)); box(6, lcd);
    const e = (a, c) => { g.fillStyle = c; g.fillRect(6, 6 + a, S - 12, 1); g.fillRect(6 + a, 6, 1, S - 12); };
    e(2, mix(lcd, '#000000', .06)); e(1, mix(lcd, '#000000', .14)); e(0, mix(lcd, '#000000', .28));
    g.fillStyle = mix(lcd, '#ffffff', .35); g.fillRect(7, S - 7, S - 13, 1); g.fillRect(S - 7, 7, 1, S - 13);
    [[0, 0], [S - 1, 0], [0, S - 1], [S - 1, S - 1]].forEach(([x, y]) => g.clearRect(x, y, 1, 1));
    return cv.toDataURL();
  }
  function paint(){
    const set = (k, url) => root.style.setProperty('--' + k, `url(${url})`);
    const key = v('key'), line = v('line'), acc = v('accent'), sec = v('second'), thi = v('third'), panel = v('panel');
    const op = mix(key, sec, .34);
    Object.entries({ red: '#ff5d5d', num: mix(key, '#ffffff', .05), op, fn: mix(line, '#ffffff', .02), acc, thi, sec }).forEach(([n, c]) => { root.style.setProperty('--face-' + n, c); set('cap-' + n, cap(c)); set('cap-' + n + '-dn', cap(c, true)); });
    set('frame', frame(panel, line)); set('bezel', bezel(line, v('lcd')));
    scene.recolour();
  }

  /* ---------- header scenes ---------- */
  // Drawn at 1 art pixel = 2 CSS pixels. The backdrop is painted once (PixTime's follows the real
  // time of day); only stars and whatever is passing through are redrawn, and nothing runs while
  // the app is hidden.
  const scene = (() => {
    const CALM = matchMedia('(prefers-reduced-motion: reduce)'), KIND = cfg.scene || 'train', K = '#0a0a12';
    let cv, g, back, W = 0, H = 0, C = {}, stars = [], x = null, timer = null, tick = 0, gy = 0;
    const R = (c, a, b, w, h, ctx = g) => { ctx.fillStyle = c; ctx.fillRect(a | 0, b | 0, w, h); };
    function mount(el){
      cv = document.createElement('canvas'); cv.className = 'scene'; cv.setAttribute('aria-hidden', 'true'); el.classList.add('scenehead'); el.prepend(cv); g = cv.getContext('2d'); size();
      new ResizeObserver(size).observe(el);
      document.addEventListener('visibilitychange', () => { if (document.hidden){ clearInterval(timer); timer = null; } else { recolour(); idle(); } });
      idle(); setInterval(() => { if (!document.hidden) go(); }, 45000); setTimeout(go, 1200);
      if (KIND === 'station') setInterval(() => { if (!document.hidden) recolour(); }, 60000);
    }
    function size(){ const r = cv.parentNode.getBoundingClientRect(), w = Math.round(r.width / 2), h = Math.round(r.height / 2); if (!w || (w === W && h === H)) return; W = cv.width = w; H = cv.height = h; recolour(); }
    // [top, middle, horizon] of the sky, plus how much of the stars shows
    function sky(){
      const { bg, acc, thi } = C, dusk = [bg, mix(bg, mix(acc, '#c2188a', .7), .42), mix(bg, acc, .62)];
      const night = [mix(bg, '#000010', .35), mix(bg, '#2a3a8a', .3), mix(bg, '#5a5ac0', .42)], day = [mix('#3f8fe0', bg, .35), mix('#6cc0f5', bg, .2), mix('#d6f2ff', bg, .08)], pink = [bg, mix(bg, '#b0308a', .45), mix(bg, '#ff9a5a', .75)];
      if (KIND === 'city') return [[mix(bg, '#000010', .3), mix(bg, thi, .16), mix(bg, acc, .32)], 1];
      if (KIND === 'sky') return [[mix(bg, acc, .22), mix(bg, acc, .5), mix(mix(bg, acc, .7), '#ffffff', .35)], .35];
      if (KIND !== 'station') return [dusk, 1];
      const h = new Date().getHours() + new Date().getMinutes() / 60;
      return h < 5 || h >= 21 ? [night, 1] : h < 7.5 || h >= 18.5 ? [pink, .5] : [day, 0];
    }
    function disc(b, cx, cy, r, c, hi, haze){ for (let y = -r; y <= r; y++){ const w = Math.round(Math.sqrt(r * r + r - y * y)); if (haze && y > 1 && y % 3 === 0) continue; R(y < -r * .4 ? hi : c, cx - w, cy + y, w * 2, 1, b); } }
    function recolour(){
      if (!cv || !W) return;
      const bg = v('bg'), acc = v('accent'), sec = v('second'), thi = v('third'), ink = v('ink');
      C = { bg, acc, sec, thi, ink, rail: mix(bg, '#c8cce0', .62), tie: mix(bg, '#6b4a3a', .7), bed: mix(bg, '#4a4658', .6), dark: mix(bg, '#000000', .45) };
      const [bands, st] = sky(), [top, mid, low] = bands;
      back = canvas(W, H); const b = back.getContext('2d'); gy = H - 6;
      for (let y = 0; y < gy; y++){ // two-step dithered sky
        const t = Math.min(1, y / Math.max(1, gy - 8)) * 2, a = t < 1 ? top : mid, z = t < 1 ? mid : low, f = t >= 2 ? 1 : t % 1;
        for (let i = 0; i < W; i++) R(f > BAYER[y & 3][i & 3] / 16 ? z : a, i, y, 1, 1, b);
      }
      const ridge = (amp, base, f, c, lit) => { for (let i = 0; i < W; i++){ const h = Math.round(base + amp * (Math.sin(i * f) + .6 * Math.sin(i * f * 2.3 + 1.7) + .3 * Math.sin(i * f * 5.1))), y = gy - h; R(c, i, y, 1, h, b); R(lit, i, y, 1, 1, b); if ((i + y) & 1) R(lit, i, y + 1, 1, 1, b); } };
      const track = () => { R(C.bed, 0, gy, W, 6, b); for (let i = 0; i < W; i++) if ((i * 7 + 3) % 5 < 2) R(mix(C.bed, '#ffffff', .12), i, gy + 3 + (i % 3), 1, 1, b); for (let i = 1; i < W; i += 5) R(C.tie, i, gy + 2, 3, 2, b); R(C.rail, 0, gy + 1, W, 1, b); R(mix(C.rail, '#000000', .45), 0, gy + 2, W, 1, b); };
      const pines = () => { for (let i = 6; i < W; i += 13){ const h = 4 + (i * 7 % 4); for (let k = 0; k < h; k++){ const w = 1 + (k >> 1); R(C.dark, i - (w >> 1), gy - h + k, w, 1, b); } } };
      if (KIND === 'city') city(b);
      else if (KIND === 'sky'){
        const cl = mix(low, '#ffffff', .55), cs = mix(low, '#ffffff', .2);
        [[.62, 8, 17], [.79, 16, 12], [.5, 20, 9]].forEach(([p, y, w]) => { const a = Math.round(W * p); R(cs, a - w, y + 2, w * 2, 2, b); R(cl, a - w + 1, y + 1, w * 2 - 3, 2, b); R(cl, a - (w >> 1), y - 1, w, 2, b); R(cl, a - 2, y - 3, w >> 1, 2, b); });
        ridge(2.6, 7, .05, mix(mid, sec, .25), mix(low, sec, .4)); ridge(1.4, 4, .09, mix(C.dark, '#2f8a4a', .55), mix('#6cc05a', bg, .25)); R(mix(C.dark, '#2f8a4a', .5), 0, gy, W, 6, b);
        for (let i = 0; i < W; i += 3) R(mix('#6cc05a', bg, .35), i + (i % 2), gy + (i * 5 % 5), 1, 1, b);
        const m = Math.round(W * .86); R(K, m, gy - 2, 3, 6, b); R(K, m - 5, gy - 9, 13, 8, b); R('#4a78d8', m - 4, gy - 8, 11, 6, b); R('#8fb4ff', m - 4, gy - 8, 11, 1, b); R('#24407e', m - 4, gy - 3, 11, 1, b); R('#ffffff', m - 2, gy - 6, 4, 2, b); R('#ee4b4b', m + 7, gy - 12, 1, 6, b); R('#ee4b4b', m + 7, gy - 12, 3, 2, b); // mailbox
      } else {
        const day = KIND === 'station' && !st;
        if (KIND === 'station'){
          const h = new Date().getHours() + new Date().getMinutes() / 60, up = h >= 5 && h < 21, p = up ? (h - 5) / 16 : ((h + 3) % 24) / 8, cx = Math.round(W * (.08 + .84 * p)), cy = gy - 6 - Math.round(Math.sin(Math.PI * p) * 3); // stays under the title
          if (up) disc(b, cx, cy, 5, mix('#ffd23f', '#ffffff', .15), '#fff6c8'); else { disc(b, cx, cy, 5, '#e8ecff', '#ffffff'); R('#b8c0e8', cx - 2, cy - 1, 2, 2, b); R('#b8c0e8', cx + 1, cy + 2, 2, 1, b); }
        } else { const sun = mix(acc, '#fff2c0', .6); disc(b, Math.round(W * .7), gy - 9, 8, sun, mix(sun, '#ffffff', .4), true); }
        ridge(3.2, 9, .055, day ? mix('#5f9f8a', bg, .25) : mix(mid, sec, .22), day ? '#8fd0a8' : mix(low, sec, .35));
        ridge(1.8, 4, .11, day ? mix('#2f7a4a', bg, .2) : mix(C.dark, sec, .16), day ? '#5fb35a' : mix(mid, sec, .3));
        pines(); if (KIND === 'station') station(b, Math.round(W * .3), !day); track();
      }
      stars = st ? Array.from({ length: Math.round(W / 9 * st) }, (_, i) => [(i * 47 + 11) % W, (i * 29 + 5) % Math.max(4, H - 26), i % 7]).filter(([a, b]) => a > W * .64 || b < 3) : []; // none behind the title
      draw();
    }
    function station(b, a, lit){ // brick halt with a platform clock showing the real hour
      const wall = '#a5573f', w = lit ? '#ffd86a' : '#9fd4ee';
      R(K, a - 3, gy - 12, 40, 2, b); R(C.acc, a - 2, gy - 13, 38, 1, b); R(K, a, gy - 11, 34, 11, b); R(wall, a + 1, gy - 10, 32, 9, b); for (let y = 0; y < 9; y += 2) for (let i = y & 2 ? 2 : 4; i < 32; i += 5) R('#7a3a2e', a + i, gy - 10 + y, 1, 1, b);
      [3, 9, 24].forEach(i => { R(K, a + i, gy - 8, 5, 5, b); R(w, a + i + 1, gy - 7, 3, 3, b); }); R(K, a + 16, gy - 8, 5, 8, b); R('#5f3a2a', a + 17, gy - 7, 3, 6, b);
      R(K, a + 40, gy - 9, 1, 9, b); disc(b, a + 41, gy - 11, 4, K, K); disc(b, a + 41, gy - 11, 2, '#f4f4ff', '#ffffff'); const h = new Date().getHours() % 12 / 12 * 2 * Math.PI; R(K, a + 41, gy - 11, 1, 1, b); R(K, a + 41 + Math.round(Math.sin(h) * 2), gy - 11 - Math.round(Math.cos(h) * 2), 1, 1, b); 
      R(mix(C.rail, C.bg, .3), a - 12, gy - 1, 64, 2, b);
    }
    function city(b){
      const far = mix(C.bg, C.thi, .2), near = mix(C.bg, '#000000', .35);
      for (let i = -3, n = 0; i < W; n++){ const w = 7 + (n * 5) % 7, h = 9 + (n * 11) % 10; R(far, i, gy - h, w, h, b); R(mix(far, '#ffffff', .15), i, gy - h, w, 1, b); for (let y = gy - h + 2; y < gy - 1; y += 3) for (let k = i + 1; k < i + w - 1; k += 2) if ((k * 3 + y * 7 + n) % 5 < 1) R(mix(far, C.thi, .6), k, y, 1, 1, b); i += w + 1; }
      for (let i = 4, n = 0; i < W; n++){ // shopfronts with awnings
        const w = 17 + (n * 7) % 8, h = 8 + (n * 5) % 5, c = [C.acc, C.sec, C.thi, '#ff5d8f'][n % 4]; R(K, i, gy - h, w, h, b); R(near, i + 1, gy - h + 1, w - 2, h - 1, b); R(mix(C.thi, '#fff6d0', .5), i + 2, gy - 4, w - 8, 3, b); R('#5b6080', i + w - 5, gy - 5, 3, 5, b);
        for (let k = 0; k < w - 2; k++) R(k % 4 < 2 ? c : '#ffffff', i + 1 + k, gy - 6, 1, 1 + (k % 4 < 2 ? 1 : 0), b); R(c, i + 3, gy - h + 1, w - 6, 1, b); i += w + 3 + (n % 3) * 2;
      }
      R('#5b6080', 0, gy, W, 1, b); R('#23253a', 0, gy + 1, W, 5, b); for (let i = 2; i < W; i += 9) R('#ffd23f', i, gy + 4, 4, 1, b);
      for (let i = 13; i < W; i += 46){ R(K, i, gy - 12, 1, 12, b); R('#fff3b0', i - 1, gy - 13, 3, 2, b); }
    }
    const wheels = (a, y, list) => list.forEach(o => { R(K, a + o, y - 2, 3, 3); R('#9aa0bd', a + o + 1, y - 1, 1, 1); });
    function loco(a, y){ // wide-cab freight engine, nose to the right
      const c = C.acc, hi = mix(c, '#ffffff', .45), lo = mix(c, '#05051a', .4);
      R(K, a, y - 12, 34, 11); R(K, a + 27, y - 14, 8, 13); R(K, a + 34, y - 9, 5, 8);
      R(c, a + 1, y - 11, 26, 7); R(hi, a + 1, y - 11, 26, 1); R(lo, a + 1, y - 5, 26, 1);
      R('#ffffff', a + 1, y - 8, 26, 1);                                                       // stripe
      for (let i = 3; i < 16; i += 3) R(lo, a + i, y - 10, 2, 1);                              // grilles
      R('#5b6080', a + 5, y - 13, 5, 1); R('#5b6080', a + 13, y - 13, 5, 1);                   // fans
      R(c, a + 28, y - 13, 6, 9); R(hi, a + 28, y - 13, 6, 1); R('#bfe9ff', a + 29, y - 11, 2, 3); R('#bfe9ff', a + 32, y - 11, 2, 3); R('#ffffff', a + 32, y - 11, 1, 1);
      R(c, a + 34, y - 8, 4, 5); R(hi, a + 34, y - 8, 4, 1); R(lo, a + 28, y - 5, 10, 1);
      R('#fff3b0', a + 37, y - 7, 1, 2); R('#34384f', a + 1, y - 3, 36, 1); R('#5b6080', a + 13, y - 3, 10, 2);
      wheels(a, y, [2, 6, 10, 25, 29, 33]);
      for (let i = 0; i < 9; i++) if ((i + tick) % 2) R('#fff3b0', a + 39 + i, y - 6 - (i >> 2), 1, 1 + (i >> 2) * 2); // headlight
    }
    function car(a, y, kind){
      const c = [C.sec, C.thi, mix(C.acc, '#7a3a2a', .6), mix(C.sec, '#8a8fa8', .6)][kind], hi = mix(c, '#ffffff', .4), lo = mix(c, '#05051a', .45);
      R(K, a - 3, y - 3, 3, 1);
      if (kind === 1){ R(K, a, y - 10, 24, 8); R(K, a + 9, y - 12, 6, 2); R(c, a + 1, y - 9, 22, 6); R(hi, a + 2, y - 9, 20, 1); R('#ffffff', a + 3, y - 8, 7, 1); R(lo, a + 1, y - 4, 22, 1); R(c, a + 10, y - 11, 4, 1); [6, 17].forEach(i => R(lo, a + i, y - 9, 1, 6)); }
      else { R(K, a, y - 12, 24, 11); R(c, a + 1, y - 11, 22, 8); R(hi, a + 1, y - 11, 22, 1); R(lo, a + 1, y - 4, 22, 1); for (let i = 3; i < 23; i += 3) R(lo, a + i, y - 10, 1, 6); if (kind !== 3){ R(lo, a + 9, y - 10, 6, 6); R(hi, a + 9, y - 10, 1, 6); } else for (let i = 1; i < 23; i += 2) R('#34384f', a + i, y - 12, 2, 1); }
      R('#34384f', a + 1, y - 3, 22, 1); wheels(a, y, [2, 6, 15, 19]);
    }
    function auto(a, y, c, kind){ // 0 hatchback, 1 city bus, 2 delivery truck
      const hi = mix(c, '#ffffff', .45), lo = mix(c, '#05051a', .4), gl = '#bfe9ff';
      if (kind === 1){ R(K, a, y - 12, 30, 11); R(c, a + 1, y - 11, 28, 9); R(hi, a + 1, y - 11, 28, 1); for (let i = 2; i < 27; i += 5) R(gl, a + i, y - 9, 4, 3); R('#ffffff', a + 1, y - 5, 28, 1); R(lo, a + 1, y - 3, 28, 1); wheels(a, y, [4, 21]); R('#fff3b0', a + 29, y - 4, 1, 1); }
      else if (kind === 2){ R(K, a, y - 12, 19, 11); R('#ffffff', a + 1, y - 11, 17, 9); R(c, a + 1, y - 7, 17, 2); R(K, a + 18, y - 9, 9, 8); R(c, a + 19, y - 8, 7, 6); R(hi, a + 19, y - 8, 7, 1); R(gl, a + 22, y - 7, 3, 2); wheels(a, y, [3, 20]); R('#fff3b0', a + 26, y - 4, 1, 1); }
      else { R(K, a, y - 6, 20, 5); R(K, a + 4, y - 9, 11, 4); R(c, a + 1, y - 5, 18, 3); R(hi, a + 1, y - 5, 18, 1); R(gl, a + 5, y - 8, 4, 3); R(gl, a + 10, y - 8, 4, 3); R(lo, a + 1, y - 3, 18, 1); wheels(a, y, [3, 14]); R('#fff3b0', a + 19, y - 4, 1, 1); R('#ee4b4b', a, y - 4, 1, 1); }
    }
    function biplane(a, y){ // air-mail plane towing a string of letters
      const c = C.sec, hi = mix(c, '#ffffff', .45), lo = mix(c, '#05051a', .4);
      R(K, a, y - 9, 26, 6); R(K, a + 9, y - 13, 12, 2); R(K, a + 7, y - 4, 13, 2); R(K, a - 1, y - 12, 5, 5);
      R(c, a + 1, y - 8, 22, 4); R(hi, a + 1, y - 8, 22, 1); R(lo, a + 1, y - 5, 22, 1); R(c, a, y - 11, 3, 4); R('#ffffff', a + 10, y - 13, 10, 1); R('#ffffff', a + 8, y - 3, 11, 1); [11, 18].forEach(i => R(K, a + i, y - 11, 1, 3)); R('#bfe9ff', a + 14, y - 10, 3, 2); R('#34384f', a + 23, y - 8, 2, 4);
      R('#e8ecff', a + 26, y - (tick & 1 ? 11 : 8), 1, tick & 1 ? 9 : 3); R(K, a + 14, y - 2, 3, 2);
      for (let n = 0; n < 3; n++){ const l = a - 14 - n * 14, w = y - 9 + Math.round(Math.sin(tick / 3 + n)); R(K, l + 9, y - 7, 5, 1); R(K, l, w, 10, 7); R('#ffffff', l + 1, w + 1, 8, 5); R('#9aa0bd', l + 1, w + 1, 1, 1); R('#9aa0bd', l + 2, w + 2, 1, 1); R('#9aa0bd', l + 8, w + 1, 1, 1); R('#9aa0bd', l + 7, w + 2, 1, 1); R('#ee4b4b', l + 4, w + 3, 2, 2); }
    }
    const RUN = {
      train: { len: 175, step: 3, draw: (a, y) => { for (let i = 0; i < 5; i++) car(a - (i + 1) * 27, y, [0, 1, 3, 2, 1][i]); loco(a, y); } },
      city: { len: 130, step: 2, draw: (a, y) => { auto(a, y, C.acc, 0); auto(a - 44, y, C.sec, 2); auto(a - 92, y, C.thi, 1); } },
      sky: { len: 75, step: 1.5, draw: (a, y) => biplane(a, y - 3 + Math.round(Math.sin(tick / 6))) }
    }, run = RUN[KIND] || RUN.train;
    function draw(){
      if (!back) return;
      g.drawImage(back, 0, 0);
      stars.forEach(([a, b, p]) => { const on = (tick + p) % 7; if (on > 1) R(on > 4 ? C.ink : mix(C.bg, C.ink, .5), a, b, 1, 1); });
      if (x !== null && H >= 36) run.draw(x, H - 5); // no room under the title in a short header
    }
    function idle(){ if (x !== null && timer) return; clearInterval(timer); timer = null; if (x !== null) return roll(); draw(); if (!CALM.matches) timer = setInterval(() => { tick++; draw(); }, 700); }
    function roll(){ clearInterval(timer); timer = setInterval(() => { tick++; x += run.step; if (x - run.len > W){ x = null; clearInterval(timer); timer = null; idle(); return; } draw(); }, 50); }
    function go(){ if (!cv || x !== null || H < 36 || CALM.matches || document.hidden) return; x = -44; roll(); }
    return { mount, recolour, go };
  })();

  paint(); // before first paint, so keys never flash unstyled
  addEventListener('themechange', paint);
  return { icon, glyph, go: () => scene.go(), mount: el => scene.mount(el), ICONS };
})();
