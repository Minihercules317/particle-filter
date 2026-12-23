# Changelog

All code in this project is written by Claude (Anthropic's AI model); see the README's "Who did what" section.

## 1.0.1

- Zones you make on a friend's LAN world are still there the next time it's opened to LAN. Before, they were kept under its address, which changes each time. They now belong to the host's and world's name, as the multiplayer screen lists it, so two worlds of the same name from the same host share them. Zones kept under the address the world has when you next join it from that list move over. Joining by typing an address still goes by that address (contributed by [SpysyWeeb](https://github.com/SpysyWeeb), using Claude)
- If saving your settings fails because another program has `config/filtercore.json` open for a moment (an antivirus scanner, a search indexer or a sync folder such as OneDrive), Filter Core now tries again instead of giving up. If saving keeps failing, it says so once in chat and keeps trying, rather than only writing to the log while your changes are lost at the next restart
- Rules for a block tag (`*@#c:ores`) now follow the game's tags when they change, after `/reload` or when a server sends new ones. Before, they kept using the old tags until you changed a rule or switched worlds
- A scan finishing while you type a number on the Scan page no longer resets the box you're typing in
- Hovering a row of a big scan result no longer redoes the same work every frame, which could make the menu stutter with many zones
- Walking with the menu open no longer stops other mods that change how you move (auto-walk, controller support and the like) from working while the menu is open
- In singleplayer, the check for zones saved under a world's old name now runs once when you join, not every tick
- On 1.20.1, a button or switch scrolled half out of a list no longer shows its tooltip when the mouse is over the part that's cut off
- Dragging the menu window against the edge of the screen no longer rebuilds the whole menu every frame
- With no filter installed, the Scan and Hidden pages now say so instead of showing an empty scan
- The menu takes about half as long to draw
- Changing one filter's rules, or naming a zone, no longer makes the other filters start over with theirs

## 1.0.0

First release. Filter Core is the shared base of Particle Filter and the filter mods built on it: one menu (opened with `/filter`, with the Scan, Hidden and Zones pages and a quick start guide), one set of zones, the rules and their Active rules switch, Hold to Show Everything, zone outlines, and the Config screen's settings. It hides nothing by itself: install it together with a filter mod such as Particle Filter. Client-side only, for NeoForge 1.21.1 and Forge 1.20.1.

- Everything Particle Filter 1.3.0 had in its menu works as before, now shared: every filter installed adds its own rows to the same Scan page and its own entries to the same zones
- Your rules, zones and settings from Particle Filter are read from `particlefilter.json` the first time it starts and kept in `config/filtercore.json` from then on. `particlefilter.json` is left untouched, so going back to Particle Filter 1.3.0 still finds your rules (without anything you changed after updating)
