// Hand-picked Deezer editor playlists (same as the Android app): original recordings only.
const m = (id, title) => ({ id: String(id), title });
const u = (id) => `https://images.unsplash.com/photo-${id}?w=800&q=75`;
const g = (h) => `https://cdn-images.dzcdn.net/images/misc/${h}/500x500-000000-80-0-0.jpg`;

export const eras = [
    { id: 'top-au', title: 'Top 100 Australia', flag: true, image: u('1470229722913-7c0e2dbbafd3'), mixes: [m(1313616925, 'Top 100 Australia')] },
    { id: 'top-us', title: 'Top 100 USA', flag: true, image: u('1501281668745-f7f57925c3b4'), mixes: [m(1313621735, 'Top 100 USA')] },
    { id: 'top-uk', title: 'Top 100 UK', flag: true, image: u('1461360370896-922624d12aa1'), mixes: [m(1111142221, 'Top 100 UK')] },
    { id: 'decade-2020s', title: 'The 2020s', image: u('1524678606370-a47ad25cb82a'), mixes: [m(13650203641, '20s Pop'), m(12547421383, '2020s Rap'), m(13693489781, '2020s Rock')] },
    { id: 'decade-2010s', title: 'The 2010s', image: u('1516450360452-9312f5e86fc7'), mixes: [m(8282573142, '10s Pop'), m(5411628342, '2010s R&B'), m(8074581462, '2010s Pop Rock'), m(4888783264, 'Pop Rewind')] },
    { id: 'decade-2000s', title: 'The 2000s', image: u('1519892300165-cb5542fb47c7'), mixes: [m(8326097522, '00s Pop'), m(8873748882, '00s Happy Hits'), m(2021626162, '2000s R&B'), m(4676818664, '2000s Rap'), m(1419215845, '2000s Rock')] },
    { id: 'decade-90s', title: "The '90s", image: u('1483412033650-1015ddeb83d1'), mixes: [m(878989033, '90s Hits'), m(8311123682, '90s Pop'), m(1728093421, '90s Rock'), m(5014738124, '90s R&B'), m(1724212365, '90s Rap'), m(4135981802, '90s Dance'), m(8403350722, '90s Ballads')] },
    { id: 'decade-80s', title: "The '80s", image: u('1518972559570-7cc1309f3229'), mixes: [m(867825522, '80s Hits'), m(8512471762, '80s Pop'), m(8621268482, '80s Rock'), m(1913763402, '80s Party'), m(8403360702, '80s Ballads')] },
    { id: 'decade-70s', title: "The '70s", image: u('1461360228754-6e81c478b882'), mixes: [m(1470022445, '70s Hits'), m(1405240385, '70s Rock'), m(8374111862, '70s Soul'), m(2015058202, 'Disco'), m(8403499142, '70s Ballads')] },
    { id: 'oldies', title: 'Golden Oldies', image: u('1470019693664-1d202d2c0907'), mixes: [m(620264073, '60s Hits'), m(9002635962, '60s Happy Hits'), m(1437011185, '60s Rock'), m(8462280522, '60s Soul')] },
];
export const heroMix = eras[0].mixes[0];

export const genres = [
    { id: 'pop', label: 'Pop', image: g('db7a604d9e7634a67d45cfc86b48370a'), mixes: [m(1036183001, 'Pop Essentials'), m(1964085082, 'Feel Good Pop'), m(2097558104, 'Party Hits'), m(1311397405, 'Love Ballads')] },
    { id: 'hiphop', label: 'Rap/Hip Hop', image: g('5c27115d3b797954afff59199dad98d1'), mixes: [m(1677006641, 'Hot Urban'), m(1976915302, 'East Coast'), m(2979302822, 'West Coast'), m(1724212365, '90s Rap'), m(4676818664, '2000s Rap')] },
    { id: 'rock', label: 'Rock', image: g('b36ca681666d617edd0dcb5ab389a6ac'), mixes: [m(1306931615, 'Rock Essentials'), m(761604441, 'Hard Rock'), m(3126664682, 'Rock Road Trip'), m(1030833471, 'Power Ballads'), m(1371750135, 'Punk')] },
    { id: 'dance', label: 'Dance', image: g('bd5fdfa1a23e02e2697818e09e008e69'), mixes: [m(706093725, 'Global Dance Hits'), m(2113355604, 'Feel Good Dance'), m(1495242491, 'Mainstage'), m(4135981802, '90s Dance')] },
    { id: 'rnb', label: 'R&B', image: g('68a43aec844708e693cb99f47814153b'), mixes: [m(1999466402, 'R&B Hits'), m(4160013622, 'Women of R&B'), m(8869955482, 'Slow Jams'), m(5014738124, '90s R&B')] },
    { id: 'indie', label: 'Alternative', image: g('fd252ab727d9a3b0b3c29014873f8f57'), mixes: [m(8716319082, 'Indie Rock'), m(9372936102, 'The Indie Cafe'), m(2296059482, 'Lazy Indie'), m(1431800665, 'Grunge')] },
    { id: 'country', label: 'Country', image: g('6eca3188f724f04843a15e3e575751a5'), mixes: [m(1130102843, 'Country Hits'), m(1294431447, 'Country Essentials'), m(1290569037, 'Country Party'), m(1132251583, 'New Country')] },
    { id: 'soul', label: 'Soul & Funk', image: g('3d5e8aab99b95bfa7ac7e9e466e7781e'), mixes: [m(1257789321, 'Soul Essentials'), m(4485213484, 'Feel Good Soul'), m(2015058202, 'Disco'), m(11031322722, 'Retro Soul')] },
    { id: 'electro', label: 'Electro', image: g('15df4502c1c58137dae5bdd1cc6f0251'), mixes: [m(9590427822, 'Deep House'), m(8850416822, 'Disco House'), m(1936903262, 'EDM Workout')] },
    { id: 'metal', label: 'Metal', image: g('f14f9fde9feb38ca6d61960f00681860'), mixes: [m(1388965575, 'Metal Hits'), m(1367442165, 'Nu Metal'), m(8981140762, 'Hair Metal')] },
    { id: 'reggae', label: 'Reggae', image: g('7b901a98628cf879e1465f1dfd697e00'), mixes: [m(2448918882, 'Reggae Essentials')] },
    { id: 'jazz', label: 'Jazz', image: g('91468ecc5dfdd19c42a43d2cbdf27059'), mixes: [m(1615514485, 'Jazz Essentials'), m(5314690902, 'Smooth Jazz'), m(1914526462, 'Chill Jazz')] },
    { id: 'blues', label: 'Blues', image: g('1abb6810098d4015bdc860c91bcfd2b6'), mixes: [m(1767932902, 'Blues Essentials')] },
    { id: 'latin', label: 'Latin Music', image: g('069c9888538799748960781f098b5f4b'), mixes: [m(3482267886, 'Feel Good Latin'), m(789123393, 'Reggaeton Classics'), m(3279798822, 'New Latin')] },
    { id: 'kids', label: 'Kids', image: g('b0b8efcbc3cb688864ce69da0061e525'), mixes: [m(1962379246, 'Disney Hits'), m(11817251201, 'Disney Classics'), m(7399742904, 'Dancing Kids')] },
];

export const moods = [
    { id: 'chill', title: 'Chill', mix: m(1925105902, 'Chill Vibes') },
    { id: 'energetic', title: 'Energetic', mix: m(2153050122, 'Workout') },
    { id: 'romantic', title: 'Romantic', mix: m(8663763702, 'Love Classics') },
    { id: 'focus', title: 'Focus', mix: m(1910344822, 'Relaxation') },
    { id: 'party', title: 'Party', mix: m(2097558104, 'Party Hits') },
    { id: 'sunshine', title: 'Sunshine', mix: m(1479458365, 'Happy Hits') },
];

export const christmas = [m('8454338222+3773404202', 'All Christmas'), m(8454338222, 'Christmas Hits'), m(3773404202, 'Classics'), m(3833591862, 'Christmas Pop'), m(3776416642, 'Cozy Christmas'), m(3850597162, 'Jazzy Christmas')];
