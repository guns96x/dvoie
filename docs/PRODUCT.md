# Dvoie: продуктове дослідження і план

Месенджер для двох людей. Мета: щоб ним було **приємніше** користуватися, ніж Telegram чи WhatsApp, а не просто «так само».

## 1. Що люди цінують у месенджерах

| Що | Чому це важливо | Звідки |
|---|---|---|
| **Миттєвість** | WhatsApp здається швидшим за iMessage, бо повідомлення з'являється в чаті одразу, ще до відправки. Зволікання сприймається як «гальмує». | UX Planet про WhatsApp |
| **Відгук на кожен дотик** | За Telegram хвалять те, що кожне натискання одразу дає видимий відгук, а анімації швидкі. | Аудит UX Telegram |
| **Надійність і простота** | WhatsApp виграв за рахунок того, що «просто працює», а не завдяки функціям. | Netguru |
| **Знайомі патерни** | Не винаходити заново: свайп для відповіді, довгий тап, галочки — люди вже це знають. | PubNub |
| **Не ховати функції** | Мінус Telegram: багато сховано в довгий тап і глибокі меню, і люди про це не знають. | Аудит UX Telegram |
| **Навчати без туторіалів** | Модальні «тури» ніхто не читає. Краще підказки прямо в інтерфейсі. | Stream |

### Що дратує (скарги на Telegram)
- спам і незнайомці → **у Dvoie знайти вас можна лише за точним нікнеймом, а прочитати листування неможливо**;
- глюки сповіщень і звуків → надійні пуші, свої м'які звуки;
- складно, перевантажено → тільки потрібне.

## 2. Тактильний відгук (вібрація)

Android має готові «смислові» вібрації, і система сама підлаштовує їх під телефон і налаштування користувача:
- `CONFIRM` для успішної дії (повідомлення надіслано), `REJECT` для помилки (Android 11+);
- рекомендація Android: **чіткі, короткі, «хрусткі»** відгуки, а не довге гудіння;
- **не вібрувати на кожну дрібницю**, лише на значущі моменти;
- застосунок не може і не повинен обходити системне налаштування «вібровідгук вимкнено».

**У Dvoie:** легкий «тік» на свайпі-відповіді, коли досягнуто порогу; підтвердження при надсиланні; «відмова» при помилці; відчутний відгук на початку запису голосового й при фіксації запису; легкий тап на реакції.

## 3. Звуки

- **М'які, короткі, тихі**: без різких атак, щоб звук не втомлював;
- **різні звуки для різних подій**: «Якщо все звучить однаково, звук нічого не означає»;
- власний звук сповіщень робить застосунок впізнаваним (Apple, WWDC);
- обережно з частотою: люди отримують 60–100 сповіщень на день.

**У Dvoie:** тихий «свуш» при надсиланні, м'який «поп» при отриманні, коли чат відкритий; лише коли телефон не в беззвучному режимі; вимикається в налаштуваннях.

## 4. Рух і анімації

- Material 3 Expressive переходить на **пружинні (spring) анімації**: вони природніші, а жести можна перервати посередині;
- окремі пружини для руху й розміру, і окремі для прозорості й кольору;
- більшим елементам потрібен довший рух.

**У Dvoie:** нові повідомлення плавно «виїжджають», реакції «стрибають», кнопки реагують пружно.

## 5. Голосові: що люди люблять (WhatsApp)

- швидкість **1× → 1,5× → 2×** одним тапом;
- **справжня хвиля голосу** замість смужки, перемотування тапом по хвилі;
- продовження з місця, де зупинились;
- **автоматичне відтворення наступного** голосового;
- позначка «ще не прослухано».

## 6. Особливе для пари (Between та інші застосунки для пар)

Найпопулярніший застосунок для пар Between побудований саме як приватний чат на двох. Люди цінують:
- лічильник **«разом N днів»** і важливі дати з відліком;
- **«скриньку спогадів»**: спільний альбом фото й нотаток, хронологію стосунків;
- милі стікери й «живі» реакції.

## 7. План

### ✅ Версія 0.3 (зараз)
- [x] Система тактильних відгуків
- [x] Звуки надсилання й отримання (синтезовані, м'які)
- [x] Голосові: швидкість 1×/1,5×/2×, справжня хвиля, перемотування, автовідтворення наступного, позначка «не прослухано»
- [x] Подвійний тап ставить ❤️ (як в Instagram чи iMessage)
- [x] Плавна поява повідомлень і пружні анімації
- [x] Налаштування: звуки, вібрація, тема (системна, світла, темна)

### Версія 0.4
- [ ] Аудіо- й відеодзвінки (WebRTC)
- [ ] Відеокружечки: передня й задня камера, спалах, підсвічування екраном
- [ ] Лічильник «разом N днів» у профілі пари

### Далі
- [ ] Скринька спогадів (спільний альбом)
- [ ] Стікери, анімовані емодзі
- [ ] Пошук по повідомленнях
- [ ] Шпалери чату на вибір
- [ ] Резервна копія історії (зашифрована)
- [ ] Блокування застосунку відбитком пальця
- [ ] Самоновлення застосунку з сайту

## Джерела
- [UX Planet: 3 design choices that make WhatsApp the best](https://uxplanet.org/3-design-choices-that-make-whatsapp-the-best-instant-messenger-edaa433d92de)
- [Stream: Chat UX Best Practices](https://getstream.io/blog/chat-ux/)
- [Netguru: Messaging App UX](https://www.netguru.com/blog/messaging-app-ux)
- [PubNub: Common features of chat apps](https://www.pubnub.com/blog/the-common-features-of-chat-apps)
- [Android: HapticFeedbackConstants](https://developer.android.com/reference/android/view/HapticFeedbackConstants)
- [Android: UX foundation for haptic framework](https://source.android.com/devices/input/haptics/haptics-ux-foundation)
- [icons8: UI sounds](https://blog.icons8.com/?p=949)
- [The Art of Soft UI Sounds](https://creatorsoundspro.com/the-art-of-soft-ui-sounds-how-subtle-notification-audio-shapes-modern-apps-games)
- [Apple WWDC 2017: Designing Sound](https://developer.apple.com/videos/play/wwdc2017/803)
- [Tech Advisor: WhatsApp voice messaging improvements](https://www.techadvisor.com/article/744931/whatsapp-voice-messaging-just-got-a-lot-better.html)
- [Stream: Voice recordings and audio playback](https://getstream.io/chat/docs/sdk/react/features/rich-content/voice-recordings-and-audio-playback/)
- [Paired: Best apps for couples](https://www.paired.com/articles/best-apps-for-couples)
- [Connected vs Between](https://connectedcouples.app/compare/connected-vs-between)
- [Kimola: Telegram user feedback](https://kimola.com/reports/uncover-key-insights-on-telegram-messenger-user-feedback-app-store-bg-153568)
- [Unstar: WhatsApp vs Telegram vs Signal complaints 2026](https://unstar.app/blog/messaging-app-reviews-whatsapp-telegram-signal-imessage-2026)
- [Material Components: Motion](https://raw.githubusercontent.com/material-components/material-components-android/master/docs/theming/Motion.md)
