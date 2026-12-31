// Copyright (c) 2026 Moh-F. All rights reserved. Proprietary source-available license, see LICENSE.
package com.mohdev.store.core

/** Texts of the installation on Samsung TVs. */
object SamsungWords {
    val button = Tri("تثبيت على التلفاز", "Install on the TV", "Auf dem TV installieren")
    val how = Tri(
        "هذا التطبيق لتلفزيونات Samsung. يثبّته المتجر من هذا الجهاز مباشرة إذا كان مع التلفاز على نفس الشبكة.",
        "This app is for Samsung TVs. The store installs it directly from this device when both are in the same network.",
        "Diese App ist für Samsung-TVs. Der Store installiert sie direkt von diesem Gerät, wenn beide im selben Netzwerk sind.")
    val title = Tri("التثبيت على تلفاز Samsung", "Install on a Samsung TV", "Auf einem Samsung-TV installieren")
    val yourTv = Tri("التلفاز", "TV", "TV")
    val searching = Tri("جارٍ البحث عن التلفاز في الشبكة…", "Looking for the TV in your network…", "TV wird im Netzwerk gesucht…")
    val none = Tri(
        "لم يظهر أي تلفاز Samsung. شغّل التلفاز وتأكد أنه على نفس الشبكة، أو اكتب عنوانه. تجده في إعدادات التلفاز: الشبكة، ثم حالة الشبكة، ثم إعدادات IP.",
        "No Samsung TV was found. Switch the TV on and check that it is in the same network, or type its address. The TV shows it in its settings: Network, Network Status, IP Settings.",
        "Kein Samsung-TV gefunden. TV einschalten und prüfen, ob er im selben Netzwerk ist, oder seine Adresse eingeben. Der TV zeigt sie in den Einstellungen: Netzwerk, Netzwerkstatus, IP-Einstellungen.")
    val choose = Tri("اختر التلفاز", "Choose the TV", "TV auswählen")
    val searchAgain = Tri("بحث من جديد", "Search again", "Erneut suchen")
    val address = Tri("عنوان التلفاز", "Address of the TV", "Adresse des TVs")
    val connect = Tri("اتصال", "Connect", "Verbinden")
    val noAnswer = Tri("لم يرد تلفاز Samsung على هذا العنوان.", "No Samsung TV answered at this address.", "Unter dieser Adresse antwortet kein Samsung-TV.")
    val prepare = Tri("تجهيز التلفاز (مرة واحدة)", "Prepare the TV (once)", "TV vorbereiten (einmalig)")
    val wrongHost = Tri(
        "وضع المطوّر مفعّل لجهاز آخر ({ip}). غيّر العنوان إلى عنوان هذا الجهاز. بعدها لن يتصل الجهاز السابق حتى تعيد عنوانه.",
        "Developer mode is on, but for another device ({ip}). Change the address to the one of this device. The other device can then no longer connect until you change it back.",
        "Der Entwicklermodus ist für ein anderes Gerät aktiv ({ip}). Die Adresse auf dieses Gerät ändern. Das andere Gerät kann sich dann nicht mehr verbinden, bis sie zurückgestellt wird.")
    val steps = listOf(
        Tri("افتح Apps على التلفاز.", "Open Apps on the TV.", "Auf dem TV „Apps“ öffnen."),
        Tri("اكتب 12345 بالريموت. إذا لم تكن فيه أرقام فافتح لوحة الأرقام من زر 123.", "Type 12345 with the remote. Without number keys, open the number pad with the 123 button.", "Mit der Fernbedienung 12345 eingeben. Ohne Zifferntasten den Ziffernblock mit der Taste 123 öffnen."),
        Tri("شغّل Developer mode، واكتب هذا العنوان في \u2066Host PC IP\u2069:", "Switch Developer mode on and type this address as Host PC IP:", "Developer mode einschalten und diese Adresse als Host PC IP eingeben:"),
        Tri("اضغط OK، ثم افصل التلفاز عن الكهرباء 30 ثانية وشغّله من جديد.", "Press OK, then unplug the TV for 30 seconds and switch it on again.", "OK drücken, dann den TV 30 Sekunden vom Strom trennen und wieder einschalten."),
    )
    val keepAddress = Tri(
        "قد يتغير عنوان هذا الجهاز لاحقاً. ثبّته في الراوتر حتى لا تعيد هذه الخطوات.",
        "The address of this device may change later. Reserve it in the router and you will not have to repeat this.",
        "Die Adresse dieses Geräts kann sich ändern. Im Router fest zuweisen, dann muss das nicht wiederholt werden.")
    val check = Tri("فحص الآن", "Check now", "Jetzt prüfen")
    val ready = Tri("التلفاز جاهز للتثبيت", "The TV is ready", "Der TV ist bereit")
    val connecting = Tri("جارٍ الاتصال بالتلفاز…", "Connecting to the TV…", "Verbindung zum TV…")
    val sending = Tri("جارٍ إرسال التطبيق إلى التلفاز", "Sending the app to the TV", "App wird an den TV gesendet")
    val installing = Tri("جارٍ التثبيت على التلفاز", "Installing on the TV", "Installation auf dem TV")
    val done = Tri("تم التثبيت على التلفاز", "Installed on the TV", "Auf dem TV installiert")
    val open = Tri("فتح على التلفاز", "Open on the TV", "Auf dem TV öffnen")
    val permit = Tri("اختيار ملف الإذن", "Choose the permission file", "Berechtigungsdatei wählen")
    val permitSaved = Tri("حُفظ ملف الإذن. أعد التثبيت الآن.", "The permission file is saved. Install again now.", "Die Berechtigungsdatei ist gespeichert. Jetzt erneut installieren.")
    val permitWrong = Tri("هذا ليس ملف device-profile.xml.", "This is not a device-profile.xml file.", "Das ist keine Datei device-profile.xml.")
    val answer = Tri("رد التلفاز", "Answer of the TV", "Antwort des TVs")

    fun phase(p: TvPhase): Tri = when (p) {
        TvPhase.DOWNLOADING -> Words.downloading
        TvPhase.CONNECTING -> connecting
        TvPhase.SENDING -> sending
        TvPhase.INSTALLING -> installing
        TvPhase.DONE -> done
        TvPhase.FAILED -> Tri("لم يكتمل التثبيت", "Not installed", "Nicht installiert")
    }

    fun problem(p: TvProblem): Tri = when (p) {
        TvProblem.DOWNLOAD -> Words.problem(Problem.NETWORK)
        TvProblem.WRONG_FILE -> Words.problem(Problem.CHECKSUM)
        TvProblem.UNSIGNED -> Tri(
            "ملف هذا التطبيق غير موقّع، وتلفاز Samsung يرفضه. التوقيع من داخل المتجر غير متوفر بعد، فثبّته من الكمبيوتر حسب شرح التثبيت.",
            "The file of this app is not signed and Samsung TVs refuse it. Signing inside the store is not available yet; install it from a computer as the install guide shows.",
            "Die Datei dieser App ist nicht signiert, Samsung-TVs lehnen sie ab. Signieren im Store ist noch nicht möglich; bitte laut Anleitung vom PC installieren.")
        TvProblem.OTHER_TV -> Tri(
            "ملف هذا التطبيق موقّع لتلفاز آخر، ولا يقبله هذا التلفاز. التوقيع لتلفازك من داخل المتجر غير متوفر بعد.",
            "The file of this app is signed for a different TV, so this one does not accept it. Signing for your TV inside the store is not available yet.",
            "Die Datei dieser App ist für einen anderen TV signiert, dieser nimmt sie nicht an. Signieren für deinen TV ist im Store noch nicht möglich.")
        TvProblem.EXPIRED -> Tri("انتهت صلاحية توقيع هذا الملف. يحتاج التطبيق إصداراً جديداً.", "The signature of this file has expired. The app needs a new release.", "Die Signatur dieser Datei ist abgelaufen. Die App braucht eine neue Version.")
        TvProblem.NOT_FOUND -> Tri("التلفاز لا يرد. تأكد أنه يعمل وعلى نفس الشبكة.", "The TV does not answer. Check that it is on and in the same network.", "Der TV antwortet nicht. Prüfen, ob er eingeschaltet und im selben Netzwerk ist.")
        TvProblem.REFUSED -> Tri(
            "رفض التلفاز الاتصال. تأكد من تشغيل Developer mode وأن العنوان فيه هو عنوان هذا الجهاز، ثم افصل التلفاز عن الكهرباء 30 ثانية.",
            "The TV refused the connection. Check that Developer mode is on with the address of this device, then unplug the TV for 30 seconds.",
            "Der TV hat die Verbindung abgelehnt. Prüfen, ob der Developer mode mit der Adresse dieses Geräts aktiv ist, dann den TV 30 Sekunden vom Strom trennen.")
        TvProblem.PERMIT -> Tri(
            "رفض التلفاز توقيع التطبيق. بعض التلفزيونات (مثل موديلات 2017) تحتاج ملف الإذن device-profile.xml من مجلد شهادة Samsung على الكمبيوتر. انقله إلى هذا الجهاز ثم اختره هنا.",
            "The TV refused the signature of the app. Some TVs (such as models of 2017) need the permission file device-profile.xml from the Samsung certificate folder on the computer. Copy it to this device and choose it here.",
            "Der TV hat die Signatur abgelehnt. Manche TVs (etwa Modelle von 2017) brauchen die Datei device-profile.xml aus dem Samsung-Zertifikatsordner am PC. Auf dieses Gerät kopieren und hier auswählen.")
        TvProblem.OTHER_AUTHOR -> Tri(
            "النسخة الموجودة على التلفاز موقّعة بشهادة أخرى. احذفها من التلفاز أولاً ثم ثبّت من هنا (تُحذف إعداداتها).",
            "The copy on the TV is signed with a different certificate. Remove it from the TV first, then install from here (its settings are deleted).",
            "Die Version auf dem TV hat ein anderes Zertifikat. Erst vom TV löschen, dann hier installieren (Einstellungen gehen verloren).")
        TvProblem.SPACE -> Tri("لا توجد مساحة كافية على التلفاز.", "Not enough space on the TV.", "Nicht genug Speicher auf dem TV.")
        TvProblem.LOST -> Tri("انقطع الاتصال بالتلفاز أثناء العمل. أعد المحاولة.", "The connection to the TV was lost. Try again.", "Die Verbindung zum TV ist abgebrochen. Erneut versuchen.")
        TvProblem.OTHER -> Tri("رفض التلفاز التثبيت.", "The TV refused the installation.", "Der TV hat die Installation abgelehnt.")
    }
}
