// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

/** Every text of the app in the three languages. */
object Words {
    val apps = Tri("التطبيقات", "Apps", "Apps")
    val search = Tri("بحث", "Search", "Suche")
    val searchHint = Tri("ابحث عن تطبيق أو اكتب رقمه", "Search for an app or type its number", "App suchen oder Nummer eingeben")
    val device = Tri("جهازي", "My device", "Mein Gerät")
    val settings = Tri("الإعدادات", "Settings", "Einstellungen")

    val install = Tri("تثبيت", "Install", "Installieren")
    val update = Tri("تحديث", "Update", "Aktualisieren")
    val updateAll = Tri("تحديث الكل", "Update all", "Alle aktualisieren")
    val open = Tri("فتح", "Open", "Öffnen")
    val uninstall = Tri("إزالة", "Uninstall", "Deinstallieren")
    val cancel = Tri("إلغاء", "Cancel", "Abbrechen")
    val retry = Tri("إعادة المحاولة", "Try again", "Erneut versuchen")
    val details = Tri("تفاصيل", "Details", "Details")
    val share = Tri("مشاركة", "Share", "Teilen")
    val refresh = Tri("فحص الآن", "Check now", "Jetzt prüfen")
    val close = Tri("إغلاق", "Close", "Schließen")
    val back = Tri("رجوع", "Back", "Zurück")
    val allow = Tri("فتح الإعداد", "Open the setting", "Einstellung öffnen")

    val all = Tri("الكل", "All", "Alle")
    val phone = Tri("جوال وتابلت", "Phone & tablet", "Handy & Tablet")
    val tv = Tri("Android TV", "Android TV", "Android TV")
    val fireTv = Tri("Fire TV", "Fire TV", "Fire TV")
    val samsung = Tri("تلفاز Samsung", "Samsung TV", "Samsung-TV")

    val updates = Tri("التحديثات", "Updates", "Updates")
    val updatesReady = Tri("تحديثات متوفرة", "Updates available", "Updates verfügbar")
    val upToDate = Tri("كل تطبيقاتك محدّثة", "All your apps are up to date", "Alle Apps sind aktuell")
    val myApps = Tri("تطبيقات المتجر على هذا الجهاز", "Store apps on this device", "Store-Apps auf diesem Gerät")
    val otherApps = Tri("تطبيقات أخرى على الجهاز", "Other apps on this device", "Andere Apps auf diesem Gerät")
    val noneInstalled = Tri("لم تثبّت أي تطبيق من المتجر بعد", "Nothing from this store is installed yet", "Noch nichts aus diesem Store installiert")
    val installed = Tri("مثبّت", "Installed", "Installiert")
    val waiting = Tri("في الانتظار", "Waiting", "Wartet")
    val downloading = Tri("جارٍ التنزيل", "Downloading", "Wird geladen")
    val confirm = Tri("وافق على التثبيت في نافذة Android", "Confirm in Android's window", "Im Android-Fenster bestätigen")
    val noteProgress = Tri("تقدّم التنزيل", "Download progress", "Download-Fortschritt")
    val noteInstalls = Tri("التثبيت", "Installations", "Installationen")
    val noteDone = Tri("تم التثبيت", "Installed", "Installiert")
    val noteQuestion = Tri("بقي تأكيد واحد", "One confirmation left", "Noch eine Bestätigung")
    val noteQuestionText = Tri("اضغط هنا ووافق ليكتمل التثبيت.", "Tap here and confirm to finish the installation.", "Hier tippen und bestätigen, um die Installation abzuschließen.")
    val installing = Tri("جارٍ التثبيت…", "Installing…", "Wird installiert…")
    val tooOld = Tri("يحتاج Android {v} أو أحدث", "Needs Android {v} or newer", "Benötigt Android {v} oder neuer")
    val noRelease = Tri("لا يوجد إصدار بعد", "No release yet", "Noch keine Version")
    val offline = Tri("لا يوجد اتصال، هذه آخر قائمة محفوظة", "Offline: this is the last saved list", "Offline: zuletzt gespeicherte Liste")
    val nothing = Tri("تعذّر تحميل المتجر. تأكد من الإنترنت.", "The store could not be loaded. Check the internet connection.", "Der Store konnte nicht geladen werden. Internetverbindung prüfen.")
    val noResults = Tri("لا نتائج", "No results", "Keine Treffer")

    val about = Tri("عن التطبيق", "About this app", "Über diese App")
    val features = Tri("الميزات", "Features", "Funktionen")
    val whatsNew = Tri("ما الجديد", "What's new", "Neuigkeiten")
    val history = Tri("الإصدارات السابقة", "Earlier versions", "Frühere Versionen")
    val showAll = Tri("عرض الكل", "Show all", "Alle anzeigen")
    val info = Tri("معلومات", "Information", "Informationen")
    val version = Tri("الإصدار", "Version", "Version")
    val installedVersion = Tri("المثبّت الآن", "Installed now", "Jetzt installiert")
    val updated = Tri("آخر تحديث", "Updated", "Aktualisiert")
    val size = Tri("الحجم", "Size", "Größe")
    val downloads = Tri("التنزيلات", "Downloads", "Downloads")
    val requires = Tri("يتطلب", "Requires", "Benötigt")
    val shortLink = Tri("الرابط القصير", "Short link", "Kurzlink")
    val privacyPolicy = Tri("سياسة الخصوصية", "Privacy policy", "Datenschutzerklärung")
    val howTo = Tri("شرح الاستخدام", "How to use", "So geht’s")
    val guide = Tri("شرح التثبيت", "Install guide", "Installationsanleitung")
    val samsungHow = Tri(
        "هذا التطبيق لتلفزيونات Samsung. Samsung لا تسمح لأي متجر بتثبيت تطبيقات على تلفازها، فيُثبَّت من كمبيوتر مرة واحدة، وبعدها يحدّث نفسه.",
        "This app is for Samsung TVs. Samsung does not let any store install apps on its TVs, so it is installed from a computer once and updates itself afterwards.",
        "Diese App ist für Samsung-TVs. Samsung erlaubt keinem Store, Apps auf seinen TVs zu installieren. Sie wird einmal vom PC installiert und aktualisiert sich danach selbst.")

    val permTitle = Tri("السماح بالتثبيت", "Allow installing", "Installation erlauben")
    val permText = Tri(
        "يحتاج المتجر إذناً مرة واحدة لتثبيت التطبيقات. في الصفحة التالية فعّل «متجر موفارو» ثم ارجع، ويبدأ التثبيت وحده.",
        "The store needs your permission once to install apps. On the next page switch \"Mofaro Store\" on and come back; the installation then starts by itself.",
        "Der Store braucht einmal die Erlaubnis, Apps zu installieren. Auf der nächsten Seite „Mofaro Store“ einschalten und zurückkehren; die Installation startet dann von selbst.")

    fun problem(p: Problem?): Tri = when (p) {
        Problem.NETWORK -> Tri("انقطع التنزيل. تأكد من الإنترنت ثم أعد المحاولة، وسيكمل من حيث توقف.", "The download was interrupted. Check the internet and try again; it continues where it stopped.", "Der Download wurde unterbrochen. Internet prüfen und erneut versuchen; er wird fortgesetzt.")
        Problem.CHECKSUM -> Tri("الملف المنزَّل غير سليم ولم يُثبَّت. أعد المحاولة.", "The downloaded file was damaged and was not installed. Try again.", "Die geladene Datei war beschädigt und wurde nicht installiert. Erneut versuchen.")
        Problem.SPACE -> Tri("لا توجد مساحة كافية على الجهاز. احذف تطبيقاً لا تحتاجه من «جهازي».", "Not enough space on the device. Remove an app you do not need under \"My device\".", "Nicht genug Speicher. Unter „Mein Gerät“ eine nicht benötigte App entfernen.")
        Problem.PERMISSION -> Tri("الجهاز لم يسمح للمتجر بالتثبيت.", "The device did not allow the store to install.", "Das Gerät hat die Installation nicht erlaubt.")
        Problem.SIGNATURE -> Tri("النسخة المثبّتة موقّعة بمفتاح مختلف. أزلها أولاً ثم ثبّت من هنا (تُحذف بياناتها).", "The installed copy is signed with a different key. Uninstall it first, then install from here (its data is deleted).", "Die installierte Version hat einen anderen Schlüssel. Erst deinstallieren, dann hier installieren (Daten gehen verloren).")
        Problem.BLOCKED -> Tri("منع الجهاز التثبيت (Play Protect أو الرقابة الأبوية).", "The device blocked the installation (Play Protect or parental controls).", "Das Gerät hat die Installation blockiert (Play Protect oder Jugendschutz).")
        Problem.WRONG_FILE -> Tri("الملف المنزَّل ليس هذا التطبيق، ولم يُثبَّت.", "The downloaded file is not this app and was not installed.", "Die geladene Datei ist nicht diese App und wurde nicht installiert.")
        else -> Tri("لم يكتمل التثبيت.", "The installation did not finish.", "Die Installation wurde nicht abgeschlossen.")
    }

    val loadingStep = Tri("تحميل الإعدادات", "Loading settings", "Einstellungen laden")
    val catalogStep = Tri("تحميل المتجر", "Loading the store", "Store laden")
    val checkSelf = Tri("فحص تحديث المتجر الآن", "Check for a store update now", "Jetzt nach Store-Update suchen")
    val selfUpToDate = Tri("المتجر على آخر إصدار، أو لا يوجد اتصال", "The store is up to date, or there is no connection", "Der Store ist aktuell oder es besteht keine Verbindung")
    val viewLog = Tri("عرض سجل الأخطاء", "View log", "Protokoll anzeigen")
    val clearLog = Tri("مسح السجل", "Clear log", "Protokoll löschen")
    val reset = Tri("إعادة الإعدادات الافتراضية", "Reset all settings", "Alle Einstellungen zurücksetzen")
    val deviceCode = Tri("كود الجهاز", "Device code", "Gerätecode")
    val codeLater = Tri("يظهر بعد أول اتصال بالإنترنت", "appears after the first connection", "erscheint nach der ersten Verbindung")
    val codeOff = Tri("الإحصاءات مطفأة", "statistics are off", "Statistik ist aus")
    val copied = Tri("نُسخ كود الجهاز", "Device code copied", "Gerätecode kopiert")
    val done = Tri("تم", "Done", "Fertig")
    val lanOpen = Tri("افتح من متصفح الهاتف:", "Open on your phone:", "Auf dem Handy öffnen:")
    val privacy = Tri(
        "قائمة تطبيقاتك تبقى على هذا الجهاز ولا تُرسل لأحد. الاتصال فقط بـ GitHub لجلب المتجر والتطبيقات، وبإحصاء مع كود الجهاز يمكن إيقافه.",
        "The list of your apps stays on this device and is never sent. The app only contacts GitHub for the store and the apps, and sends statistics with the device code, which you can switch off.",
        "Die Liste deiner Apps bleibt auf diesem Gerät. Die App verbindet sich nur mit GitHub (Store und Apps) und sendet eine abschaltbare Statistik mit dem Gerätecode.")
}
