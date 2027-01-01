#!/usr/bin/env bash
# Checks the media sources from the build machine: which pages answer, channel ids, sample API answers.
# Never fails the build. Results land in out/media-check.txt.
set -u
mkdir -p out
o=out/media-check.txt
ua='Mozilla/5.0 (Linux; Android 13; Infinix X6528) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36'
st() { printf '%s %s\n' "$(curl -s -o /dev/null -w '%{http_code} %{url_effective}' -L --max-time 25 -A "$ua" "$1")" "$1" >>"$o"; }
{
echo "== pages"; } >"$o"
for u in https://mangaplus.shueisha.co.jp/updates https://comikey.com/ https://global.manga-up.com/ https://comics.inkr.com/ https://omoi.com/ https://www.omoi.com/ https://mangaplaza.com/ https://global.bookwalker.jp/ https://globalcomix.com/ \
  https://www.webtoons.com/en/originals https://www.webtoons.com/en/canvas https://tapas.io/ https://www.tappytoon.com/en https://www.lezhinus.com/en https://comic.naver.com/webtoon https://www.pocketcomics.com/ https://page.kakao.com/ \
  https://www.bilibili.tv/en/anime https://www.crunchyroll.com/ https://www.nfb.ca/ https://www.viddsee.com/ https://watch.plex.tv/ https://www.iq.com/ https://www.viu.com/ott/ph/en https://www.peppercarrot.com/en/ ; do st "$u"; done
echo "== youtube handles" >>"$o"
for h in MuseAsia MusePhilippines MusePH AniOneAsia GUNDAMINFO gundaminfo TMSAnimeChannel TMSAnime animepoweredbyremow REMOW bilibiliglobal TencentVideoAnimation RegalEntertainment RegalFilms StarCinema VivaFilms FilmRiseMovies Viddsee; do
  page=$(curl -sL --max-time 25 -A "$ua" -H 'Accept-Language: en' "https://www.youtube.com/@$h")
  id=$(grep -o '"externalId":"UC[^"]*"' <<<"$page" | head -1)
  t=$(grep -o '<title>[^<]*' <<<"$page" | head -1)
  subs=$(grep -o '"subscriberCountText":{"simpleText":"[^"]*"' <<<"$page" | head -1)
  echo "$h $id $t $subs" >>"$o"
done
echo "== archive search (only public domain or Creative Commons)" >>"$o"
lic='(licenseurl:*publicdomain* OR licenseurl:*creativecommons*)'
for q in "collection:(feature_films) AND mediatype:movies" "collection:(animationandcartoons) AND mediatype:movies" "mediatype:texts AND (subject:manga OR collection:comics OR subject:comics)" "mediatype:movies AND (subject:\"blender open movie\" OR creator:\"Blender Foundation\")"; do
  echo "-- $q" >>"$o"
  curl -s --max-time 30 -G https://archive.org/advancedsearch.php --data-urlencode "q=($q) AND $lic" -d 'fl[]=identifier' -d 'fl[]=title' -d 'fl[]=licenseurl' -d rows=6 -d output=json -d 'sort[]=downloads desc' | head -c 1500 >>"$o"; echo >>"$o"
done
echo "== archive metadata and pages for the first comic" >>"$o"
cid=$(curl -s --max-time 30 -G https://archive.org/advancedsearch.php --data-urlencode "q=(mediatype:texts AND (subject:manga OR collection:comics OR subject:comics)) AND $lic" -d 'fl[]=identifier' -d rows=1 -d output=json | grep -o '"identifier":"[^"]*"' | head -1 | cut -d'"' -f4)
echo "comic $cid" >>"$o"
curl -s --max-time 30 "https://archive.org/metadata/$cid" | head -c 1200 >>"$o"; echo >>"$o"
curl -s --max-time 30 "https://iiif.archive.org/iiif/3/$cid/manifest.json" | head -c 1500 >>"$o"; echo >>"$o"
st "https://archive.org/download/$cid/page/n1_w720.jpg"
st "https://archive.org/download/$cid/page/n1.jpg"
echo "== blender" >>"$o"
for d in https://download.blender.org/demo/movies/ https://download.blender.org/peach/bigbuckbunny_movies/ https://download.blender.org/durian/movies/ https://download.blender.org/mango/ https://studio.blender.org/films/; do
  echo "-- $d" >>"$o"; curl -sL --max-time 30 "$d" | grep -oiE 'href="[^"]+\.(mp4|mkv|mov|webm|srt)"' | head -40 >>"$o"
done
echo "== pepper and carrot" >>"$o"
for u in https://www.peppercarrot.com/0_sources/episodes.json https://www.peppercarrot.com/0_sources/episodes-v1.json https://www.peppercarrot.com/en/webcomics/peppercarrot.html; do st "$u"; curl -sL --max-time 25 "$u" | head -c 600 >>"$o"; echo >>"$o"; done
echo "== youtube feed and embed" >>"$o"
st "https://www.youtube.com/feeds/videos.xml?channel_id=UC_x5XG1OV2P6uZZ5FSM9Ttw"
echo "done" >>"$o"
exit 0
