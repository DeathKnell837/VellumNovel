"use strict";
// A made-up plugin for the app's own tests. It reads nothing but this project's page.
Object.defineProperty(exports, "__esModule", { value: true });
const { fetchText } = require("@libs/fetch");
class Made {
  constructor() { this.id = "made_broken"; this.name = "Broken Kite"; this.site = "https://raw.githubusercontent.com/"; this.version = "1.0.0"; }
  async page() { return await fetchText(this.site + "DeathKnell837/VellumNovel/HEAD/README.md"); }
  async popularNovels(page) { await this.page(); return page > 1 ? [] : [{ name: "The Lantern at Low Tide", path: "lantern" }, { name: "Paper Boats", path: "boats" }]; }
  async searchNovels(words, page) { return this.popularNovels(page); }
  async parseNovel(path) { return { path, name: "The Lantern at Low Tide", summary: "A keeper counts the ships that never came.", chapters: [{ name: "The first ship", path: path + "/1" }, { name: "The second ship", path: path + "/2" }] }; }
  async parseChapter(path) { return "<p>" + "The lamp burned all night and nobody came to the pier. ".repeat(30) + "</p>"; }
  async popularNovels() { throw new Error("made up"); }
}
exports.default = new Made();
