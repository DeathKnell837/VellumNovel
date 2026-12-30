# How NSFW sorting works, and how well

The app finds the NSFW books and says when it is Not sure. The others get no tag; below they are called Not NSFW. It does this on the phone, offline.

NSFW means explicit sexual content, or a book that is offered as adult. Violence, gore, swearing, kissing, romance, a harem, or a scene that fades out are not NSFW.

## What it looks at

- Labels: tags, the title, the description and chapter names. A clear adult label is enough. A "mature" tag only counts together with the text.
- Text: it reads chapter by chapter in stretches of 60 words and looks for several sexual words close together. One such word on its own counts for nothing. Medical words, farm animals and guns lower the score.
- The share of chapters. Four or more chapters with explicit scenes make a book NSFW. Two or three do in a book of up to a few hundred chapters. One scene in a long book gives Not sure.

It keeps only numbers and a plain reason for each book, never any of the text.

## Two rounds

1. First look: 40 chapters spread evenly over each book, plus every chapter whose name is marked as adult. If anything looks odd, that book is read in full right away.
2. Closer look: the books that looked clean are read from start to end, one piece at a time, with rests in between.

The second round matters, as the tables below show: 40 chapters often miss a few scenes in a long book.

Every answer is saved at once. If the app is closed, it goes on with the books that are left. The reader's own answer is stored apart and no scan touches it.

## How it was measured

The rules were tuned on 93 texts: public-domain novels, medical books, old sexology and erotica classics, free-licence fiction, and sets of film reviews and overheard talk. The numbers below come from texts that were not used for tuning. The rules were fixed before the first run on them and not changed after it.

### Whole books, not used for tuning

19 public-domain books from Project Gutenberg, 15 to 205 passages each: 18 in English (adventure, war, crime, horror, a western, bawdy comedy, and novels that were once called indecent) and 1 in French.

| Really is | Said NSFW | Said Not sure | Said Not NSFW |
|---|---|---|---|
| Not NSFW, English (18) | 0 | 0 | 18 |
| Not English (1) | 0 | 1 | 0 |
| NSFW (0) | - | - | - |

There is no real NSFW book in this group, so it only shows that clean books are not marked by mistake. No fitting public-domain book was found for the other side.

What the tuning texts gave (these numbers flatter the app, as the rules were made with them): a novel with two explicit chapters of 111 came out NSFW. A 1928 classic known for its sex scenes came out Not sure, because it uses few of the words the app knows. A nursing book on childbirth also came out Not sure. A 1900s study of sexuality came out NSFW.

### Mixed books, to see what share it notices

Clean chapters from the 18 English books were mixed to make books of 300 and 1500 chapters. Some chapters then got sexual words scattered in, about 90 in a stretch of 900 words. These are word counts, not real scenes, so real books will differ. 25 made-up books for each line. The numbers are percentages after the closer look; "first look" is how many were already NSFW after 40 chapters.

Plain words the app knows:

| Chapters | Explicit | First look: NSFW | NSFW | Not sure | Not NSFW |
|---|---|---|---|---|---|
| 300 | 0 | 0 | 0 | 0 | 100 |
| 300 | 1 (0.3%) | 0 | 0 | 100 | 0 |
| 300 | 3 (1%) | 36 | 100 | 0 | 0 |
| 300 | 8 (2.7%) | 80 | 100 | 0 | 0 |
| 1500 | 0 | 0 | 0 | 0 | 100 |
| 1500 | 1 (0.1%) | 0 | 0 | 100 | 0 |
| 1500 | 3 (0.2%) | 0 | 0 | 100 | 0 |
| 1500 | 8 (0.5%) | 8 | 100 | 0 | 0 |
| 1500 | 45 (3%) | 60 | 100 | 0 | 0 |

Words with stars or dots in them did the same. Flowery phrases common in translations did a little worse: of the 1500-chapter books with 8 explicit chapters, 80 were NSFW and 20 Not sure.

When the book uses words the app does not know (1500 chapters, 15 of them explicit, after the closer look):

| Kind of words | Unknown to the app | NSFW | Not sure | Not NSFW, so missed |
|---|---|---|---|---|
| Plain | 40% | 84 | 8 | 8 |
| Plain | 70% | 8 | 20 | 72 |
| Flowery, translated | 40% | 0 | 36 | 64 |
| Flowery, translated | 70% | 0 | 0 | 100 |

So "Not NSFW" means that no explicit scene was found. It is not a promise that there is none.

## Why it may do worse on translated web novels

- They use euphemisms and new slang that no list has in full, and machine translation makes up its own. The last table shows how fast that hurts.
- Fight scenes and body-training scenes share words with sex scenes. Those books may come out Not sure.
- Imported books rarely carry tags, so the text has to decide alone.
- No real translated web novel was in either group. The tests with them are still to be done by the reader, by looking at the Not sure list and correcting what is wrong.

## Speed

Measured on the build computer with books of 1500 chapters, about 9,500 letters each, read from the app's database and with the rests included: 25 ms a book for the first look, 566 ms for reading a clean book in full. For 200 such books that is 5 seconds and just under 2 minutes.

Not measured on a phone. If a slow phone needs 10 to 15 times as long, the first look takes about a minute and the closer look 20 to 30 minutes, less when most books are shorter.

The measuring scripts and texts are kept outside the repo.

## NSFW categories

Library shows the reader's own categories while NSFW is on. The app starts with seven (`FirstNsfwKinds`) and never puts one back that was deleted.

A category fills itself from the words the reader sees on it. A book goes in when a word stands in its tags, name or description, unless "no", "not" or "without" stands right before it, or when up to 30 pieces from all over the book use it at least 6 times in at least 3 pieces. Words with fewer than four letters count only outside the text. "A few scenes" and "Mostly scenes" go by the share of those pieces with an explicit scene: 15% or less, 50% or more. These limits are chosen by hand and were not measured on real NSFW books.

`nsfw_kind_marks` holds one row for each book and category: `YES` and `NO` are the reader's answers, `APP` and `MISS` what the app found. Only the last two are ever thrown away and looked up again. A book that loses its NSFW tag keeps its rows, so they are back when the tag is.
