import { composeHistoricalTranslation } from "@/i18n/ancientTranslations";
import type { SupportedLocale } from "@/i18n/messages";

const keys = [
  "Ask for an amount",
  "Note (optional)",
  "The payer sees this note before paying.",
  "This payment code is damaged or made for another network.",
] as const;
type Key = (typeof keys)[number];
type Table = Record<Key, string>;
type ModernLocale = Exclude<SupportedLocale, "en-US" | "akk-Xsux" | "egy-Egyp">;

const translations = {
  "ar-SA": {
    "Ask for an amount": "طلب مبلغ",
    "Note (optional)": "ملاحظة (اختياري)",
    "The payer sees this note before paying.":
      "يرى الدافع هذه الملاحظة قبل الدفع.",
    "This payment code is damaged or made for another network.":
      "رمز الدفع هذا تالف أو مخصّص لشبكة أخرى.",
  },
  "az-AZ": {
    "Ask for an amount": "Məbləğ istə",
    "Note (optional)": "Qeyd (istəyə bağlı)",
    "The payer sees this note before paying.":
      "Ödəyən bu qeydi ödənişdən əvvəl görür.",
    "This payment code is damaged or made for another network.":
      "Bu ödəniş kodu zədələnib və ya başqa şəbəkə üçündür.",
  },
  "ca-ES": {
    "Ask for an amount": "Demana un import",
    "Note (optional)": "Nota (opcional)",
    "The payer sees this note before paying.":
      "Qui paga veu aquesta nota abans de pagar.",
    "This payment code is damaged or made for another network.":
      "Aquest codi de pagament està malmès o és per a una altra xarxa.",
  },
  "cs-CZ": {
    "Ask for an amount": "Požádat o částku",
    "Note (optional)": "Poznámka (nepovinné)",
    "The payer sees this note before paying.":
      "Plátce tuto poznámku uvidí před zaplacením.",
    "This payment code is damaged or made for another network.":
      "Tento platební kód je poškozený nebo je určen pro jinou síť.",
  },
  "de-DE": {
    "Ask for an amount": "Betrag anfordern",
    "Note (optional)": "Notiz (optional)",
    "The payer sees this note before paying.":
      "Die zahlende Person sieht diese Notiz vor dem Bezahlen.",
    "This payment code is damaged or made for another network.":
      "Dieser Zahlungscode ist beschädigt oder gehört zu einem anderen Netzwerk.",
  },
  "es-ES": {
    "Ask for an amount": "Pedir un importe",
    "Note (optional)": "Nota (opcional)",
    "The payer sees this note before paying.":
      "Quien paga ve esta nota antes de pagar.",
    "This payment code is damaged or made for another network.":
      "Este código de pago está dañado o es de otra red.",
  },
  "fa-IR": {
    "Ask for an amount": "درخواست مبلغ",
    "Note (optional)": "یادداشت (اختیاری)",
    "The payer sees this note before paying.":
      "پرداخت‌کننده این یادداشت را پیش از پرداخت می‌بیند.",
    "This payment code is damaged or made for another network.":
      "این کد پرداخت آسیب دیده یا برای شبکهٔ دیگری است.",
  },
  "fi-FI": {
    "Ask for an amount": "Pyydä summaa",
    "Note (optional)": "Viesti (valinnainen)",
    "The payer sees this note before paying.":
      "Maksaja näkee tämän viestin ennen maksamista.",
    "This payment code is damaged or made for another network.":
      "Tämä maksukoodi on vioittunut tai tarkoitettu toiseen verkkoon.",
  },
  "fr-FR": {
    "Ask for an amount": "Demander un montant",
    "Note (optional)": "Note (facultatif)",
    "The payer sees this note before paying.":
      "La personne qui paie voit cette note avant de payer.",
    "This payment code is damaged or made for another network.":
      "Ce code de paiement est endommagé ou destiné à un autre réseau.",
  },
  "he-IL": {
    "Ask for an amount": "בקשת סכום",
    "Note (optional)": "הערה (לא חובה)",
    "The payer sees this note before paying.":
      "המשלם רואה את ההערה הזאת לפני התשלום.",
    "This payment code is damaged or made for another network.":
      "קוד התשלום הזה פגום או מיועד לרשת אחרת.",
  },
  "hi-IN": {
    "Ask for an amount": "राशि माँगें",
    "Note (optional)": "नोट (वैकल्पिक)",
    "The payer sees this note before paying.":
      "भुगतान करने वाले को भुगतान से पहले यह नोट दिखता है।",
    "This payment code is damaged or made for another network.":
      "यह भुगतान कोड खराब है या किसी दूसरे नेटवर्क के लिए है।",
  },
  "hu-HU": {
    "Ask for an amount": "Összeg kérése",
    "Note (optional)": "Megjegyzés (nem kötelező)",
    "The payer sees this note before paying.":
      "A fizető a fizetés előtt látja ezt a megjegyzést.",
    "This payment code is damaged or made for another network.":
      "Ez a fizetési kód sérült, vagy másik hálózathoz készült.",
  },
  "id-ID": {
    "Ask for an amount": "Minta jumlah tertentu",
    "Note (optional)": "Catatan (opsional)",
    "The payer sees this note before paying.":
      "Pembayar melihat catatan ini sebelum membayar.",
    "This payment code is damaged or made for another network.":
      "Kode pembayaran ini rusak atau dibuat untuk jaringan lain.",
  },
  "it-IT": {
    "Ask for an amount": "Richiedi un importo",
    "Note (optional)": "Nota (facoltativa)",
    "The payer sees this note before paying.":
      "Chi paga vede questa nota prima di pagare.",
    "This payment code is damaged or made for another network.":
      "Questo codice di pagamento è danneggiato o appartiene a un'altra rete.",
  },
  "ja-JP": {
    "Ask for an amount": "金額を指定",
    "Note (optional)": "備考（任意）",
    "The payer sees this note before paying.":
      "支払う人は、支払いの前にこの備考を確認できます。",
    "This payment code is damaged or made for another network.":
      "この支払いコードは壊れているか、別のネットワーク用です。",
  },
  "ko-KR": {
    "Ask for an amount": "금액 요청",
    "Note (optional)": "메모 (선택)",
    "The payer sees this note before paying.":
      "보내는 사람은 결제 전에 이 메모를 볼 수 있습니다.",
    "This payment code is damaged or made for another network.":
      "이 결제 코드는 손상되었거나 다른 네트워크용입니다.",
  },
  "ms-MY": {
    "Ask for an amount": "Minta jumlah tertentu",
    "Note (optional)": "Nota (pilihan)",
    "The payer sees this note before paying.":
      "Pembayar melihat nota ini sebelum membayar.",
    "This payment code is damaged or made for another network.":
      "Kod pembayaran ini rosak atau untuk rangkaian lain.",
  },
  "nb-NO": {
    "Ask for an amount": "Be om et beløp",
    "Note (optional)": "Merknad (valgfritt)",
    "The payer sees this note before paying.":
      "Betaleren ser merknaden før betaling.",
    "This payment code is damaged or made for another network.":
      "Denne betalingskoden er skadet eller laget for et annet nettverk.",
  },
  "nl-NL": {
    "Ask for an amount": "Vraag een bedrag",
    "Note (optional)": "Notitie (optioneel)",
    "The payer sees this note before paying.":
      "De betaler ziet deze notitie vóór het betalen.",
    "This payment code is damaged or made for another network.":
      "Deze betaalcode is beschadigd of voor een ander netwerk gemaakt.",
  },
  "pl-PL": {
    "Ask for an amount": "Poproś o kwotę",
    "Note (optional)": "Notatka (opcjonalnie)",
    "The payer sees this note before paying.":
      "Płacący zobaczy tę notatkę przed zapłatą.",
    "This payment code is damaged or made for another network.":
      "Ten kod płatności jest uszkodzony lub dotyczy innej sieci.",
  },
  "pt-PT": {
    "Ask for an amount": "Pedir um montante",
    "Note (optional)": "Nota (opcional)",
    "The payer sees this note before paying.":
      "Quem paga vê esta nota antes de pagar.",
    "This payment code is damaged or made for another network.":
      "Este código de pagamento está danificado ou é de outra rede.",
  },
  "ru-RU": {
    "Ask for an amount": "Запросить сумму",
    "Note (optional)": "Примечание (необязательно)",
    "The payer sees this note before paying.":
      "Плательщик увидит это примечание перед оплатой.",
    "This payment code is damaged or made for another network.":
      "Этот платёжный код повреждён или создан для другой сети.",
  },
  "sl-SI": {
    "Ask for an amount": "Zahtevaj znesek",
    "Note (optional)": "Opomba (neobvezno)",
    "The payer sees this note before paying.":
      "Plačnik vidi to opombo pred plačilom.",
    "This payment code is damaged or made for another network.":
      "Ta plačilna koda je poškodovana ali namenjena drugemu omrežju.",
  },
  "sr-RS": {
    "Ask for an amount": "Затражи износ",
    "Note (optional)": "Напомена (необавезно)",
    "The payer sees this note before paying.":
      "Платилац види ову напомену пре плаћања.",
    "This payment code is damaged or made for another network.":
      "Овај платни код је оштећен или је за другу мрежу.",
  },
  "tr-TR": {
    "Ask for an amount": "Tutar iste",
    "Note (optional)": "Not (isteğe bağlı)",
    "The payer sees this note before paying.":
      "Ödeyen kişi bu notu ödemeden önce görür.",
    "This payment code is damaged or made for another network.":
      "Bu ödeme kodu bozuk veya başka bir ağ için oluşturulmuş.",
  },
  "uk-UA": {
    "Ask for an amount": "Запросити суму",
    "Note (optional)": "Примітка (необов’язково)",
    "The payer sees this note before paying.":
      "Платник побачить цю примітку перед оплатою.",
    "This payment code is damaged or made for another network.":
      "Цей платіжний код пошкоджений або створений для іншої мережі.",
  },
  "ur-PK": {
    "Ask for an amount": "رقم طلب کریں",
    "Note (optional)": "نوٹ (اختیاری)",
    "The payer sees this note before paying.":
      "ادائیگی کرنے والا ادائیگی سے پہلے یہ نوٹ دیکھتا ہے۔",
    "This payment code is damaged or made for another network.":
      "یہ ادائیگی کوڈ خراب ہے یا کسی دوسرے نیٹ ورک کے لیے ہے۔",
  },
  "vi-VN": {
    "Ask for an amount": "Yêu cầu một số tiền",
    "Note (optional)": "Ghi chú (không bắt buộc)",
    "The payer sees this note before paying.":
      "Người trả tiền thấy ghi chú này trước khi thanh toán.",
    "This payment code is damaged or made for another network.":
      "Mã thanh toán này bị hỏng hoặc dành cho mạng khác.",
  },
  "zh-CN": {
    "Ask for an amount": "请求指定金额",
    "Note (optional)": "备注（可选）",
    "The payer sees this note before paying.": "付款人会在付款前看到此备注。",
    "This payment code is damaged or made for another network.":
      "此付款码已损坏或属于其他网络。",
  },
  "zh-TW": {
    "Ask for an amount": "請求指定金額",
    "Note (optional)": "備註（選填）",
    "The payer sees this note before paying.": "付款人會在付款前看到此備註。",
    "This payment code is damaged or made for another network.":
      "此付款碼已損壞或屬於其他網路。",
  },
} satisfies Record<ModernLocale, Table>;

const historicalSource: Table = {
  "Ask for an amount": "Request amount",
  "Note (optional)": "Note",
  "The payer sees this note before paying.": "Review this note before payment.",
  "This payment code is damaged or made for another network.":
    "Payment code is invalid for this network.",
};
const historicalTable = (locale: "akk-Xsux" | "egy-Egyp") =>
  Object.fromEntries(
    keys.map((key) => [
      key,
      composeHistoricalTranslation(locale, historicalSource[key]),
    ]),
  ) as Table;

export const PAYMENT_REQUEST_TRANSLATIONS = {
  ...translations,
  "en-US": Object.fromEntries(keys.map((key) => [key, key])) as Table,
  "akk-Xsux": historicalTable("akk-Xsux"),
  "egy-Egyp": historicalTable("egy-Egyp"),
} satisfies Record<SupportedLocale, Table>;
