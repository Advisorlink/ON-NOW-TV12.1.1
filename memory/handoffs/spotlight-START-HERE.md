# ON NOW TV Games Night — approved opening selection (Spotlight)
**Visual direction approved:** Design 02, top-left Games Night logo, raised active portal and full-screen focused artwork; 1920 × 1080 (16:9). This ZIP is an integration reference and artwork pack, not a playable APK or replacement game engine.

## What to integrate
1. Insert the opening chooser before the existing Games Night home/lobby. Use the exact standalone transparent `assets/games-night-logo.png` at the top, and use the included tile images and reference screenshot. Keep art aspect ratio and crop rather than stretching.
2. Default focus is Board Games (reference image shows Retro Arcade selected). Left/right changes focus among Board Games, Retro Arcade, Adults Only. Maintain large couch-readable labels, electric-blue selected outline, raised active card, and full-screen muted artwork that changes with focus. Cross-fade background and animate only the focus change; no network or live video required. Focus wraps only if that matches the existing app's navigation; sample clamps deliberately. Select/OK opens exactly one existing route.
3. Board Games → existing family/board/party library and its existing lobby, TV board and phone controller flow. Retro Arcade → existing ON NOW Retro Arcade console rail, A–Z library and real game launch. Adults Only → existing adult party-game area; enforce the app's existing 18+ access gate/parental PIN. If no age gate exists, require a separate configurable adult-access gate before exposing adult titles. Do not expose adult titles in Board Games. The sample's age-confirmation dialog is illustrative, not a production PIN gate.
4. Preserve all existing catalogue data, ROM/gameplay and emulator integration, phone QR/PIN pairing, same-network/session isolation, controller pairing and focus performance. Do not use the demo routes as actual gameplay, do not invent a backend or replace existing screens.
5. Back from a library should return to the chooser with the last category highlighted; Back at the opener returns to previous app/exit according to existing Games Night behavior.

## Visual dimensions (1920×1080 logical)
- Top-left logo centered x≈238 at y≈120, fitted within 330×182; alpha preserved.
- Left-aligned heading x=108, baseline/center y≈280: Where to tonight? Supporting text x=110, y≈354: Pick your world and let the games begin.
- Three cards x=95, 683, 1270; normal top=435, height=493, width=555; active top=407, height=521; all bottom aligned at y≈928. Radius ~32; gaps ~33. Bottom fades to near-black for legibility, titles y≈760 and subtitles y≈815.
- Board Games artwork: UNO party table. Retro Arcade: Mario and Sonic existing retro art. Adults Only: existing party art and 18+ badge. Assets are supplied for this project; confirm any commercial distribution rights for game brands/art before release.
- Selected card: bright sky/cyan 4–5px outline and subtle glow, raised 28px at the top, more saturated art, blue PLAY CTA; the background shows the focused category artwork darkened with a black fade so the heading stays legible. Inactive cards retain thinner muted blue borders. Do not make every tile glow heavily. Keep the 18+ badge visible when inactive or selected.
- Footer safe-area at ~95px horizontal inset; left/right Navigate and OK Select. Prefer native D-pad key mapping and accessible content descriptions, not fake buttons.
- Keep a logical 16:9 canvas and scale to the TV viewport without squeezing. Respect 5% overscan safety, do not introduce a scrolling screen. For old HK1 S905X use light textures, no live web calls and a small 100–140ms focus transition; use transforms/opacity or native animation, not expensive blur on every frame. Respect reduced motion when applicable.

## Package contents
- `reference/approved-design-02.png`: approved visual reference.
- `assets/games-night-logo.png`: standalone original transparent logo.
- `assets/board-games.jpg`, `retro-arcade.jpg`, `adults-only.jpg`: precomposed texture art, no text overlays.
- `index.html`: local standalone interactive layout example with D-pad/click focus, safe 18+ demonstration, route event examples. Open the file in a browser to inspect. No network dependencies. Use it for visual/behavior reference, then implement in the actual project's native framework.
- `integration.json`: neutral route names, geometry and selected-state tokens.

## Developer acceptance checks on actual HK1 box
- Open Games Night: exactly the three choices appear, original logo and art intact, no clipping or stretched graphics.
- Remote navigation is fast; one focus highlight only, all three selections respond to OK, no accidental activation on moving focus. Return restores previous focus.
- Board Games opens existing playable game catalogue; actual games and existing phone QR/PIN/session pairing still work.
- Retro Arcade opens the existing fast console rail, A–Z selection, real game launch and controllers. Verify a real game.
- Adults Only prompts existing age/PIN gate; cancel returns to chooser. Verify adult titles remain segregated from family library.
- No changes to existing emulator, multiplayer, game state, catalog, networking or player/controller code except opener route wiring.
- Record physical HK1 screenshots and a brief remote navigation test, report any integration mismatch, prepare the signed APK from existing app signing pipeline.
