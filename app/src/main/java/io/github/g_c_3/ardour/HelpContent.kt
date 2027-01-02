package io.github.g_c_3.ardour

// The text of the Ardour help page (DECISIONS.md 179): one section per area, each line one thing that can be done or that
// works differently from other browsers. Every new or changed feature that a person can see or use is written here in the
// same commit as the feature.
class HelpSection(val title: String, val lines: List<String>)

object HelpContent {
    const val INTRO = "Ardour is a light, private browser built on the Android System WebView already on your phone. " +
        "It has no accounts, no sync and no tracking. This page shows what it can do and where it works differently from other browsers."

    val sections: List<HelpSection> = listOf(
        HelpSection(
            "What is different",
            listOf(
                "Stealth keeps a tab out of History and removes what its session added, as you choose. Your earlier sign-ins stay.",
                "A long press on the hex is the Shredder: it shreds the open tab back to a plain start page.",
                "Tabs can be opened, closed and moved with swipes on a strip above the address bar (switch it on in Settings).",
                "One search field at a time: the start page box and the address bar do the same job, so the one you do not use fades away.",
                "What you browse stays on your phone. Ardour has no accounts, analytics or crash reports. Beyond the pages you open, it uses the network only for what you start: suggestions as you type (only the typed text), a file you choose to save, the icon of a page you pin or bookmark (the site’s desktop page may be asked for it), a logo for each site listed in History (asked of that site once), and the update check you tap (sideload version).",
            ),
        ),
        HelpSection(
            "Search and address",
            listOf(
                "Type a word to search or an address to open it. Suggestions appear as you type; only the text you typed is sent to the suggestion service of your search engine, with no cookie or identifier, and nothing is kept.",
                "On the start page, select the box in the middle or the address bar at the top: the other one fades away until you leave the first.",
                "Eng chooses the voice language, the microphone starts voice search after your tap, and the magnifier with the small arrow chooses the search engine.",
                "A tap or a swipe down on the address bar opens it for typing; the address is centred while it fits. "+
                "Paste lights up when the clipboard holds text. Settings > Show full address shows the whole address instead of the site name. Settings > Address bar behaviour picks what a tap does: Edit puts the cursor after the site name, Select selects the whole address so typing replaces it.",
            ),
        ),
        HelpSection(
            "Tabs",
            listOf(
                "The button with a number opens all your tabs as cards. The sheet opens on the tab you are using.",
                "In the sheet: the square button shows all tabs, the hex button only Stealth tabs; the switch beside + changes between cards and a list; + opens a new tab.",
                "A long press on the number button opens a new tab at once.",
                "Closing a tab shows Undo for 3 seconds. It brings the tab back as it was, with its video paused; a Stealth tab too, and nothing it holds is deleted before the time is up. Leaving Ardour ends it. Recently closed, at the bottom of the tab list, holds your last 10 closed normal tabs and loads the one you tap in a new tab. It is not saved to the phone, never lists Stealth tabs, and is emptied when Ardour closes or you clear History.",
                "Press and hold a link on a page for its sheet: where it goes, then New tab, Background, Stealth tab, Open, Peek, Copy link, Copy link text, Save link, Share and Bookmark. Tracking tags are taken off the address first. It reads only what the link says, so a link that redirects shows its first address. Peek shows the page in a card over the one you are on, in the same kind of session as this tab. It is not added to your tabs or History unless you tap Open or New tab. The site still sees a visit. In the card you can scroll and follow links; files, pop-ups and permissions are refused there.",
                "Press and hold a picture to save it, open it in a new tab or copy its address. With Save files on, View, Copy and Share download the picture first. A picture that is also a link has a switch between the picture and the link. A copied picture can be pasted into other apps, not into a site open in Ardour.",
                "Settings > Tabs has the Top bar tab header switch, the most tabs open at once (1 to 26, 12 by default) and the width and height of the header's tabs, XS to L, which work while the header is on.",
                "The Top bar tab header (Settings > Tabs) shows your tabs above the address bar. Slide it sideways, tap a tab or swipe it down to open it, swipe it up to close it, or press and hold a tab and drag it to a new place. It glides back to your open tab after 3 seconds.",
            ),
        ),
        HelpSection(
            "Stealth",
            listOf(
                "Tap the hex to turn Stealth on for the tab you are in. Each tab has its own Stealth setting. A long press on + in the tab list opens a new Stealth tab.",
                "Stealth is not a signed-out session: sites you are signed in to still know you.",
                "Hex mode is the signed-out one, where your phone's web engine can keep separate sessions. With it chosen, the hex on a fresh start page makes a Hex tab, and on a page it opens a new Hex tab beside it. A Hex tab has none of your cookies; what you open from it shares its own. It cannot be made normal, only closed. When the last of those tabs closes, their cookies and site data are emptied, and the rest is deleted the next time Ardour starts. Files you saved stay.",
                "While it is on, Ardour notes the cookies each site already had. Leaving Stealth deletes only what the session added: cookies, saved site data and the cache. Your earlier sign-ins stay.",
                "Settings > Stealth chooses what leaving does: keep always (the default), delete always, or Hex mode. It can also delete when the app closes and remove earlier sign-ins too.",
                "While Stealth is on, screenshots and screen recordings show nothing, unless you allow them in Settings. Protected media asks first, unless the site has its own choice.",
            ),
        ),
        HelpSection(
            "Shredder",
            listOf(
                "Press and hold the hex. The open tab is shredded to a plain start page at once, with no question and no Undo. The hex stays as it was, on or off.",
                "The tab's Back and Forward and its visits in History go, and the cache is cleared. Sign-ins, cookies, site data, other tabs, bookmarks and downloads stay.",
            ),
        ),
        HelpSection(
            "Menu",
            listOf(
                "Tap the three dots, or swipe down on them, to open the menu.",
                "Press and hold the three dots to pick the colour of the app: Black, White, Ember or one of nine neons.",
                "Share, Find in page, Reader mode for a clean reading view, and Print or save as PDF work on the open page.",
                "Save page keeps the open page in Bookmarks; the row then reads Saved, and a tap takes it out. In Bookmarks, tap a page to open it in the open tab, hold it to rename or delete it, or swipe it to the right to delete, with a few seconds to undo. Bookmarks stay on your phone, also after clearing browsing data, and also when saved from a Stealth tab. Uninstalling Ardour removes them. A bookmark’s icon is looked for as when pinning; one saved without an icon gets it after you open it from the list. From a Stealth tab nothing is fetched and the bookmark shows the site’s letter. Under the list, Save to a file writes all bookmarks to one file where you choose, and Add from a file takes the bookmarks from such a file, also one saved by another browser. Yours stay, an address you already have is skipped, and folders are not kept. The file is not locked: whoever can open it can read it.",
                "History lists the pages you visited in normal tabs, by day or by site, kept 3 months unless you choose otherwise in Settings (Keep history for). Its search also finds bookmarks, listed first and marked Bookmark. Pause stops saving and keeps the list. A site with several pages in a day takes one line that unfolds. A tap on a page goes to the tab that already shows it; otherwise it opens in a new tab and your open pages stay as they are. From a Stealth tab it opens in a Stealth tab. Swipe a row to the right to delete it, with a few seconds to undo. Press and hold a page to pick several (a site line picks all its pages), then delete them or remove their time: the time only, or the date and time too. A removed time cannot be brought back. The three buttons under the search choose the view, which pages show (all, bookmarked, with a time, date only or no date) and their order; the view and order are remembered, the filter is not. Matching pages also show while you type an address. Clear removes everything, what is older than a day you pick, the days you tick under Choose days, or whole sites under Choose sites, and asks first. A page visited with a date and again under No date or time is listed in both places. In Settings, What History saves can keep only the site name, and Times in History can keep only the date, or neither; both change new visits only. Pages with no date sit in a No date group. Clearing by age leaves them unless you tick the box, which takes only the groups below that day. Stealth tabs and pinned apps are never listed; a page reloaded when your tabs come back counts as visited. A site without a bookmark logo is asked for one, once; a small page icon is enlarged, and with no icon it shows its letter.",
                "Desktop site asks sites for their desktop version. Clear site data removes the cookies and saved data of the open site after you confirm.",
                "Pull a page down from its top to reload it (Settings > Pull to refresh).",
                "In a page opened as an app, pull down slowly and far from its top: first a hint shows, then letting go further down opens a bar with Theme, Darker pages, Reload and Close. Theme and Darker pages chosen there belong to that app only.",
            ),
        ),
        HelpSection(
            "Settings and updates",
            listOf(
                "Theme follows the phone or stays light or dark. App icon (Dark or Light) asks first, then changes the launcher icon. Android closes Ardour once while it does; your open tabs are saved and come back, with their pages loading again, when you open it from the new icon. Stealth tabs are not saved.",
                "Update Check asks GitHub for a newer release only when you tap it. The download is checked against its published checksum, and Android asks you to confirm the install.",
                "Default App makes Ardour the browser that opens links from other apps.",
                "Turning Stealth on erases that tab's past: its visits leave History, and Back and Forward are cleared. A page another tab also visited stays, with that tab's time. Turning it off starts recording again from the open page.",
                "Before a file is saved, a card shows its name, which you can change; the ending stays. A name already in the folder is offered with the next free number, and the message afterwards names the file as it was saved. Change picks another folder for that file; Always save here keeps it for later files, until you turn it off. Android does not let a browser pick the top of the storage, and Downloads is already the usual place.",
                "Downloads, in the menu, lists the files you saved, by day. A bar shows which types take the room; tap a type to see only those, or search and sort. Pictures and videos show a small preview, made on your phone; Ardour saves no copy of it. Press and hold a file to select it, then Share, Hide or Delete. A private list on your phone, kept only for saves from normal tabs, lets it tell when a file has moved and offer the download again; Clear download list in Settings forgets it.",
                "A running download shows a pause button in Downloads and in its notification; the play button carries on from where it stopped. A file whose server cannot carry on cannot be paused. Downloads from Stealth tabs can be paused too, but are lost if Ardour is closed and show no name in notifications.",
                "Sleep unused tabs (Settings > Browsing) frees memory by ending the page of tabs you are not using; they stay in the list with a moon and load again when opened. Auto is the default. The open tab and Stealth tabs never sleep.",
                "Keep working when minimised (Settings > Browsing) lets a page finish loading, or an upload finish, after you leave Ardour, for 5, 10, 15 or 30 minutes at most, or not at all. Android shows a notification meanwhile; Background notification, just below, takes you to the phone's switch that hides it.",
                "Diagnostics holds a page load trace and a crash log. They stay on your phone and are written to Downloads only when you tap Save.",
            ),
        ),
        HelpSection(
            "Privacy",
            listOf(
                "No telemetry, analytics, crash reports, accounts or cloud sync in Ardour's own code. Open tabs are kept in the app's private storage so they can come back when you open Ardour again; Restore tabs in Settings decides whether they do.",
                "Besides the pages you visit, Ardour connects only for the update check (on your tap), search suggestions (as you type), the icon of a page you pin or bookmark, a logo for each site listed in History, files you choose to save and pictures you view, copy or share.",
                "Privacy report (Settings > Site settings) counts the ads, trackers and font files Ardour stopped and the links it cleaned, and lists the sites that stopped the most. The numbers stay on your phone, Stealth tabs are not counted, and Clear report empties it.",
                "Delete cookies on leaving is a choice of a site (Settings > Site settings > Sites with their own choices, or the site's own screen from a page). While it is On, the site's cookies are deleted 20 seconds after you leave it and when Ardour starts again, so you are signed out of it.",
                "A site's upload button opens your phone's file picker; the page gets only the files you choose.",
                "A page that fails to load gets Ardour's own page, with a short reason and a way to try again.",
                "The web engine is Google's Android System WebView; its own traffic is outside Ardour's control.",
            ),
        ),
    )
}
