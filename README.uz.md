# Scribbit — Android uchun oflayn nutqni matnga aylantirish

[English](README.md) · [Русский](README.ru.md) · [Sayt](https://egorchenkov.github.io/scribbit/)

*Tarjima qoralama; xatolarni Issues orqali xabar qiling.*

Scribbit uchrashuv yozuvini, Telegram ovozli xabarini yoki istalgan audio faylni **toʻgʻridan-toʻgʻri
telefonda** matnga aylantiradi. Modelni yuklab olgach, internetsiz ishlashingiz mumkin.
Audio va matnni oʻzingiz ulashmaguningizcha ular telefonda qoladi. Bepul, ochiq kodli (MIT).

## Imkoniyatlar
- **Oʻzbekcha / qozoqcha** (GigaAM Multilingual), **ruscha** (GigaAM v3 — tinish belgilari bilan),
  **inglizcha** va ~100 boshqa til (Whisper Small).
- **Soʻzlovchilarni ajratish** («1-soʻzlovchi: …») — uchrashuvlar va qoʻngʻiroqlar uchun;
  ishtirokchilar sonini koʻrsatish yoki «avto» qoldirish mumkin. Koʻp soatli yozuvlar qismlarga
  boʻlib ishlanadi, xotira fayl uzunligi bilan oʻsmaydi.
- Fonda mikrofondan yozib olish (ekranni oʻchirish mumkin), bir nechta faylni birga ishlash,
  Telegram, WhatsApp, diktofon va boshqa ilovalardan «Ulashish» (audio va video).
- Natija: nusxalash, matn sifatida yuborish (messenjer yoki LLM ga), .txt saqlash; vaqt belgilari ixtiyoriy.
- Tizim jarayonni toʻxtatsa ham ish oxirgi tayyor 5 daqiqalik qismdan davom etadi.
- Interfeys oʻzbek, rus va ingliz tillarida (tizim tiliga qarab).

## Qoʻngʻiroqlarni yozish (Zoom, Teams, brauzerdagi qoʻngʻiroq)
Oddiy ilova qoʻngʻiroq ketayotgan telefonning oʻzida uni yozib ololmaydi. Android 10+ da qoʻngʻiroq
ilovasi mikrofonni maxfiy manba sifatida band qiladi, boshqa ilovalar jimlik oladi, suhbatdoshlar
ovozi esa faqat tizim ilovalariga beriladi. Bunda Scribbit yozuv boʻshligi haqida ogohlantiradi.
Nima ishlaydi:
- ikkinchi telefon yoki diktofonda baland ovozli aloqa yonida yozib, Scribbit ga «Ulashish»;
- uchrashuvni Zoom yoki Teams orqali yozib, audioni yuklab Scribbit ga «Ulashish»;
- kompyuterda tizim ovozini yozib, faylni Scribbit da ochish.

## Oʻrnatish
1. [Releases](../../releases) sahifasidan `Scribbit-X.Y.Z.apk` ni yuklab oling va telefonda oching
   (shu manbadan oʻrnatishga ruxsat bering). Android 8+ va 64-bitli ARM (arm64-v8a) kerak —
   soʻnggi yillardagi deyarli barcha telefonlar.
2. Sozlamalar (tishli belgi) → nutq modelini, uchrashuvlar uchun esa «Soʻzlovchilarni ajratish»ni yuklab oling.
3. «● Yozish», «Fayllarni tanlash» yoki «Ulashish» → «Transkripsiya».

**Ilovani** avtomatik yangilash uchun bu repozitoriyni [Obtainium](https://github.com/ImranR98/Obtainium) ga qoʻshing.

## Modellar
Nutqni tanish uchun beshta model va soʻzlovchilarni ajratish uchun alohida paket mavjud.
Yuklab olish hajmi butun MiB gacha yuqoriga yaxlitlangan.

- GigaAM Multilingual CTC (215 MiB) — oʻzbekcha / ruscha / qozoqcha, MIT.
- GigaAM v3 punct CTC (215 MiB) — ruscha, Sber, MIT.
- [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) — Telegram’ning tinish belgilarini qoʻyadigan ixcham modellari (Apache 2.0).
  Sozlamalarda **TinyASR UZ** (taxminan 35 MiB) modelini yuklab oling va tanlang. Lotin, kirill
  yoki oʻzbekcha va ruscha aralash nutq (sinov) rejimini tanlash mumkin. **TinyASR RU**
  (taxminan 34 MiB) aniq ruscha nutq uchun. Uzoqdan yozilgan ruscha nutq uchun GigaAM v3 tavsiya etiladi.
- Whisper Small (int8, 359 MiB) — OpenAI, MIT.
- Soʻzlovchilarni ajratish (40 MiB) — pyannote segmentation-3.0 (MIT) + NVIDIA TitaNet-small (CC BY 4.0).
- Nutq detektori Silero VAD (MIT) — APK ichida.

## Modellarni yangilash
Scribbit 1.2.0 dan boshlab mos modellarni yangi APK oʻrnatmasdan yangilash mumkin.
APK tarkibida raqamli imzo bilan tasdiqlangan katalog bor. Odatda Scribbit haftada bir marta
GitHubʼda katalogning yangi versiyasi borligini tekshiradi. **«Sozlamalar → Model yangilanishlari»**
boʻlimida avtomatik tekshiruvni oʻchirishingiz yoki **«Tekshirish»** tugmasini bosishingiz mumkin.

Modelning yangi versiyasini yuklab olish uchun **«Yangilash»** tugmasini bosing.
Scribbit yangi versiyaga oʻtishdan oldin fayllarning nazorat summalarini tekshiradi.
Har bir yangilangan paketning bitta oldingi versiyasi saqlanadi. Unga internetsiz qaytish mumkin.

## Maxfiylik
Scribbit nutqni telefonda taniydi va tahlil uchun maʼlumot yigʻmaydi. Internet GitHubʼdagi
katalogni tekshirish va siz tanlagan modellarni Hugging Face hamda GitHubʼdan yuklab olish
uchun kerak. Bunda ilova audio va matnni yubormaydi.

## Litsenziya
MIT — `LICENSE` ga qarang. Modellar oʻz litsenziyalari bilan tarqatiladi (yuqoridagi roʻyxat).
