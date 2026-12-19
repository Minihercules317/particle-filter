# Changelog

All code in this project is written by Claude (Anthropic's AI model); see the README's "Who did what" section.

## 1.0.0

First release. Filter Core is the shared base of Particle Filter and the filter mods built on it: one menu (opened with `/filter`, with the Scan, Hidden and Zones pages and a quick start guide), one set of zones, the rules and their Active rules switch, Hold to Show Everything, zone outlines, and the Config screen's settings. It hides nothing by itself: install it together with a filter mod such as Particle Filter. Client-side only, for NeoForge 1.21.1 and Forge 1.20.1.

- Everything Particle Filter 1.3.0 had in its menu works as before, now shared: every filter installed adds its own rows to the same Scan page and its own entries to the same zones
- Your rules, zones and settings from Particle Filter are read from `particlefilter.json` the first time it starts and kept in `config/filtercore.json` from then on. `particlefilter.json` is left untouched, so going back to Particle Filter 1.3.0 still finds your rules (without anything you changed after updating)
