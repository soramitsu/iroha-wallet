import { composeHistoricalTranslation } from "@/i18n/ancientTranslations";
import type { SupportedLocale } from "@/i18n/messages";

const keys = [
  "Previous quote",
  "Warning",
  "Updated",
  "Estimated balance after maximum debit",
  "Compare validators",
  "Close comparison",
  "Compare two validators without changing your stake selection.",
  "Daily net issuance",
  "Minted {minted} · burned {burned}",
  "Net issuance",
  "The bottom {population} of holders own {share} of the supply.",
  "More XOR was minted than burned.",
  "More XOR was burned than minted.",
  "Minting and burning were equal.",
] as const;
type Key = (typeof keys)[number];
type Table = Record<Key, string>;
type ModernLocale = Exclude<SupportedLocale, "en-US" | "akk-Xsux" | "egy-Egyp">;

const translations = {
  "ar-SA": {
    "Previous quote": "السعر السابق",
    Warning: "تحذير",
    Updated: "بعد التحديث",
    "Estimated balance after maximum debit":
      "الرصيد المقدّر بعد خصم الحد الأقصى",
    "Compare validators": "مقارنة المدققين",
    "Close comparison": "إغلاق المقارنة",
    "Compare two validators without changing your stake selection.":
      "قارن بين مدققَين دون تغيير المدقق الذي اخترته للتحصيص.",
    "Daily net issuance": "صافي الإصدار اليومي",
    "Minted {minted} · burned {burned}": "تم سكّ {minted} · تم حرق {burned}",
    "Net issuance": "صافي الإصدار",
    "The bottom {population} of holders own {share} of the supply.":
      "يمتلك أصحاب الأرصدة الأقل، الذين يمثلون {population} من الحائزين، {share} من المعروض.",
    "More XOR was minted than burned.":
      "تجاوزت كمية XOR المسكوكة الكمية المحروقة.",
    "More XOR was burned than minted.":
      "تجاوزت كمية XOR المحروقة الكمية المسكوكة.",
    "Minting and burning were equal.":
      "تساوت الكمية المسكوكة والكمية المحروقة.",
  },
  "az-AZ": {
    "Previous quote": "Əvvəlki təklif",
    Warning: "Xəbərdarlıq",
    Updated: "Yenilənmiş",
    "Estimated balance after maximum debit":
      "Maksimum məbləğ çıxıldıqdan sonra təxmini balans",
    "Compare validators": "Validatorları müqayisə et",
    "Close comparison": "Müqayisəni bağla",
    "Compare two validators without changing your stake selection.":
      "Steykinq üçün seçiminizi dəyişmədən iki validatoru müqayisə edin.",
    "Daily net issuance": "Gündəlik xalis emissiya",
    "Minted {minted} · burned {burned}":
      "Buraxılıb {minted} · yandırılıb {burned}",
    "Net issuance": "Xalis emissiya",
    "The bottom {population} of holders own {share} of the supply.":
      "Ən az balansa malik olan {population} sahib ümumi təklifin {share} hissəsinə sahibdir.",
    "More XOR was minted than burned.":
      "Buraxılan XOR miqdarı yandırılan miqdardan çoxdur.",
    "More XOR was burned than minted.":
      "Yandırılan XOR miqdarı buraxılan miqdardan çoxdur.",
    "Minting and burning were equal.":
      "Buraxılan və yandırılan miqdarlar bərabərdir.",
  },
  "ca-ES": {
    "Previous quote": "Pressupost anterior",
    Warning: "Avís",
    Updated: "Actualitzat",
    "Estimated balance after maximum debit":
      "Saldo estimat després del càrrec màxim",
    "Compare validators": "Compara validadors",
    "Close comparison": "Tanca la comparació",
    "Compare two validators without changing your stake selection.":
      "Compara dos validadors sense canviar el que has triat per delegar-hi.",
    "Daily net issuance": "Emissió neta diària",
    "Minted {minted} · burned {burned}": "Encunyat {minted} · cremat {burned}",
    "Net issuance": "Emissió neta",
    "The bottom {population} of holders own {share} of the supply.":
      "El {population} dels titulars amb menys saldo té el {share} de l’oferta.",
    "More XOR was minted than burned.":
      "S’han encunyat més XOR dels que s’han cremat.",
    "More XOR was burned than minted.":
      "S’han cremat més XOR dels que s’han encunyat.",
    "Minting and burning were equal.":
      "S’ha encunyat i cremat la mateixa quantitat.",
  },
  "cs-CZ": {
    "Previous quote": "Předchozí nabídka",
    Warning: "Upozornění",
    Updated: "Aktualizováno",
    "Estimated balance after maximum debit":
      "Odhad zůstatku po maximální srážce",
    "Compare validators": "Porovnat validátory",
    "Close comparison": "Zavřít porovnání",
    "Compare two validators without changing your stake selection.":
      "Porovnejte dva validátory bez změny výběru pro staking.",
    "Daily net issuance": "Denní čistá emise",
    "Minted {minted} · burned {burned}":
      "Vytvořeno {minted} · spáleno {burned}",
    "Net issuance": "Čistá emise",
    "The bottom {population} of holders own {share} of the supply.":
      "Držitelé s nejnižšími zůstatky ({population}) vlastní {share} celkové zásoby.",
    "More XOR was minted than burned.": "Vzniklo více XOR, než se spálilo.",
    "More XOR was burned than minted.": "Spálilo se více XOR, než vzniklo.",
    "Minting and burning were equal.": "Vzniklo a spálilo se stejné množství.",
  },
  "de-DE": {
    "Previous quote": "Vorheriger Betrag",
    Warning: "Warnung",
    Updated: "Aktualisiert",
    "Estimated balance after maximum debit":
      "Geschätzter Kontostand nach maximaler Abbuchung",
    "Compare validators": "Validatoren vergleichen",
    "Close comparison": "Vergleich schließen",
    "Compare two validators without changing your stake selection.":
      "Vergleiche zwei Validatoren, ohne deine Staking-Auswahl zu ändern.",
    "Daily net issuance": "Tägliche Nettoemission",
    "Minted {minted} · burned {burned}":
      "Geprägt {minted} · verbrannt {burned}",
    "Net issuance": "Nettoemission",
    "The bottom {population} of holders own {share} of the supply.":
      "Die {population} der Inhaber mit den kleinsten Guthaben halten {share} der Gesamtmenge.",
    "More XOR was minted than burned.":
      "Es wurden mehr XOR geprägt als verbrannt.",
    "More XOR was burned than minted.":
      "Es wurden mehr XOR verbrannt als geprägt.",
    "Minting and burning were equal.":
      "Es wurden gleich viele XOR geprägt und verbrannt.",
  },
  "es-ES": {
    "Previous quote": "Cotización anterior",
    Warning: "Advertencia",
    Updated: "Actualizado",
    "Estimated balance after maximum debit":
      "Saldo estimado tras el cargo máximo",
    "Compare validators": "Comparar validadores",
    "Close comparison": "Cerrar comparación",
    "Compare two validators without changing your stake selection.":
      "Compara dos validadores sin cambiar tu selección para la delegación.",
    "Daily net issuance": "Emisión neta diaria",
    "Minted {minted} · burned {burned}": "Acuñado {minted} · quemado {burned}",
    "Net issuance": "Emisión neta",
    "The bottom {population} of holders own {share} of the supply.":
      "El {population} de los titulares con menor saldo posee el {share} del suministro.",
    "More XOR was minted than burned.":
      "Se acuñaron más XOR de los que se quemaron.",
    "More XOR was burned than minted.":
      "Se quemaron más XOR de los que se acuñaron.",
    "Minting and burning were equal.": "Se acuñó y quemó la misma cantidad.",
  },
  "fa-IR": {
    "Previous quote": "برآورد قبلی",
    Warning: "هشدار",
    Updated: "به‌روزشده",
    "Estimated balance after maximum debit":
      "موجودی تخمینی پس از کسر حداکثر مبلغ",
    "Compare validators": "مقایسهٔ اعتبارسنج‌ها",
    "Close comparison": "بستن مقایسه",
    "Compare two validators without changing your stake selection.":
      "دو اعتبارسنج را بدون تغییر انتخاب خود برای استیک کردن مقایسه کنید.",
    "Daily net issuance": "انتشار خالص روزانه",
    "Minted {minted} · burned {burned}":
      "ضرب‌شده {minted} · سوزانده‌شده {burned}",
    "Net issuance": "انتشار خالص",
    "The bottom {population} of holders own {share} of the supply.":
      "{population} از دارندگان با کمترین موجودی، {share} از کل عرضه را در اختیار دارند.",
    "More XOR was minted than burned.":
      "مقدار XOR ضرب‌شده بیشتر از مقدار سوزانده‌شده بود.",
    "More XOR was burned than minted.":
      "مقدار XOR سوزانده‌شده بیشتر از مقدار ضرب‌شده بود.",
    "Minting and burning were equal.": "مقدار ضرب‌شده و سوزانده‌شده برابر بود.",
  },
  "fi-FI": {
    "Previous quote": "Edellinen arvio",
    Warning: "Varoitus",
    Updated: "Päivitetty",
    "Estimated balance after maximum debit":
      "Arvioitu saldo enimmäisveloituksen jälkeen",
    "Compare validators": "Vertaa validaattoreita",
    "Close comparison": "Sulje vertailu",
    "Compare two validators without changing your stake selection.":
      "Vertaa kahta validaattoria muuttamatta steikkausvalintaasi.",
    "Daily net issuance": "Päivittäinen nettoliikkeeseenlasku",
    "Minted {minted} · burned {burned}": "Luotu {minted} · poltettu {burned}",
    "Net issuance": "Nettoliikkeeseenlasku",
    "The bottom {population} of holders own {share} of the supply.":
      "Pienimpien saldojen haltijat ({population}) omistavat {share} koko tarjonnasta.",
    "More XOR was minted than burned.":
      "XOR-yksiköitä luotiin enemmän kuin poltettiin.",
    "More XOR was burned than minted.":
      "XOR-yksiköitä poltettiin enemmän kuin luotiin.",
    "Minting and burning were equal.":
      "Yksiköitä luotiin ja poltettiin yhtä paljon.",
  },
  "fr-FR": {
    "Previous quote": "Estimation précédente",
    Warning: "Avertissement",
    Updated: "Mis à jour",
    "Estimated balance after maximum debit":
      "Solde estimé après le débit maximal",
    "Compare validators": "Comparer les validateurs",
    "Close comparison": "Fermer la comparaison",
    "Compare two validators without changing your stake selection.":
      "Comparez deux validateurs sans changer votre sélection pour la délégation.",
    "Daily net issuance": "Émission nette quotidienne",
    "Minted {minted} · burned {burned}": "Créés {minted} · brûlés {burned}",
    "Net issuance": "Émission nette",
    "The bottom {population} of holders own {share} of the supply.":
      "Les {population} de détenteurs aux soldes les plus faibles possèdent {share} de l’offre.",
    "More XOR was minted than burned.": "Plus de XOR ont été créés que brûlés.",
    "More XOR was burned than minted.": "Plus de XOR ont été brûlés que créés.",
    "Minting and burning were equal.":
      "Les quantités créées et brûlées sont égales.",
  },
  "he-IL": {
    "Previous quote": "הערכה קודמת",
    Warning: "אזהרה",
    Updated: "לאחר העדכון",
    "Estimated balance after maximum debit": "יתרה משוערת לאחר החיוב המרבי",
    "Compare validators": "השוואת מאמתים",
    "Close comparison": "סגירת ההשוואה",
    "Compare two validators without changing your stake selection.":
      "אפשר להשוות בין שני מאמתים בלי לשנות את הבחירה לסטייקינג.",
    "Daily net issuance": "הנפקה יומית נטו",
    "Minted {minted} · burned {burned}": "הונפקו {minted} · נשרפו {burned}",
    "Net issuance": "הנפקה נטו",
    "The bottom {population} of holders own {share} of the supply.":
      "בידי {population} מהמחזיקים בעלי היתרות הנמוכות ביותר נמצאים {share} מההיצע.",
    "More XOR was minted than burned.":
      "כמות ה־XOR שהונפקה גדולה מהכמות שנשרפה.",
    "More XOR was burned than minted.":
      "כמות ה־XOR שנשרפה גדולה מהכמות שהונפקה.",
    "Minting and burning were equal.": "הכמות שהונפקה שווה לכמות שנשרפה.",
  },
  "hi-IN": {
    "Previous quote": "पिछला अनुमान",
    Warning: "चेतावनी",
    Updated: "अपडेट के बाद",
    "Estimated balance after maximum debit":
      "अधिकतम कटौती के बाद अनुमानित शेष राशि",
    "Compare validators": "सत्यापनकर्ताओं की तुलना करें",
    "Close comparison": "तुलना बंद करें",
    "Compare two validators without changing your stake selection.":
      "स्टेकिंग का अपना चयन बदले बिना दो सत्यापनकर्ताओं की तुलना करें।",
    "Daily net issuance": "दैनिक शुद्ध निर्गम",
    "Minted {minted} · burned {burned}":
      "{minted} मिंट किए गए · {burned} बर्न किए गए",
    "Net issuance": "शुद्ध निर्गम",
    "The bottom {population} of holders own {share} of the supply.":
      "सबसे कम बैलेंस वाले {population} धारकों के पास कुल आपूर्ति का {share} है।",
    "More XOR was minted than burned.":
      "बर्न किए गए XOR से ज़्यादा XOR मिंट किए गए।",
    "More XOR was burned than minted.":
      "मिंट किए गए XOR से ज़्यादा XOR बर्न किए गए।",
    "Minting and burning were equal.": "मिंट और बर्न की गई मात्राएँ बराबर थीं।",
  },
  "hu-HU": {
    "Previous quote": "Korábbi becslés",
    Warning: "Figyelmeztetés",
    Updated: "Frissítve",
    "Estimated balance after maximum debit":
      "Becsült egyenleg a maximális terhelés után",
    "Compare validators": "Validátorok összehasonlítása",
    "Close comparison": "Összehasonlítás bezárása",
    "Compare two validators without changing your stake selection.":
      "Hasonlíts össze két validátort a lekötéshez kiválasztott validátor módosítása nélkül.",
    "Daily net issuance": "Napi nettó kibocsátás",
    "Minted {minted} · burned {burned}":
      "Létrehozva {minted} · elégetve {burned}",
    "Net issuance": "Nettó kibocsátás",
    "The bottom {population} of holders own {share} of the supply.":
      "A legkisebb egyenlegű tulajdonosok ({population}) részesedése a teljes készletből {share}.",
    "More XOR was minted than burned.":
      "Több XOR jött létre, mint amennyit elégettek.",
    "More XOR was burned than minted.":
      "Több XOR-t égettek el, mint amennyi létrejött.",
    "Minting and burning were equal.":
      "A létrehozott és az elégetett mennyiség azonos.",
  },
  "id-ID": {
    "Previous quote": "Estimasi sebelumnya",
    Warning: "Peringatan",
    Updated: "Diperbarui",
    "Estimated balance after maximum debit":
      "Perkiraan saldo setelah debit maksimum",
    "Compare validators": "Bandingkan validator",
    "Close comparison": "Tutup perbandingan",
    "Compare two validators without changing your stake selection.":
      "Bandingkan dua validator tanpa mengubah pilihan staking Anda.",
    "Daily net issuance": "Penerbitan bersih harian",
    "Minted {minted} · burned {burned}": "Dicetak {minted} · dibakar {burned}",
    "Net issuance": "Penerbitan bersih",
    "The bottom {population} of holders own {share} of the supply.":
      "{population} pemegang dengan saldo terendah memiliki {share} dari total pasokan.",
    "More XOR was minted than burned.":
      "Jumlah XOR yang dicetak lebih besar daripada yang dibakar.",
    "More XOR was burned than minted.":
      "Jumlah XOR yang dibakar lebih besar daripada yang dicetak.",
    "Minting and burning were equal.": "Jumlah yang dicetak dan dibakar sama.",
  },
  "it-IT": {
    "Previous quote": "Preventivo precedente",
    Warning: "Avviso",
    Updated: "Aggiornato",
    "Estimated balance after maximum debit":
      "Saldo stimato dopo l’addebito massimo",
    "Compare validators": "Confronta validatori",
    "Close comparison": "Chiudi confronto",
    "Compare two validators without changing your stake selection.":
      "Confronta due validatori senza cambiare la selezione per lo staking.",
    "Daily net issuance": "Emissione netta giornaliera",
    "Minted {minted} · burned {burned}": "Coniati {minted} · bruciati {burned}",
    "Net issuance": "Emissione netta",
    "The bottom {population} of holders own {share} of the supply.":
      "Il {population} dei titolari con i saldi più bassi possiede il {share} dell’offerta.",
    "More XOR was minted than burned.":
      "Sono stati coniati più XOR di quanti ne siano stati bruciati.",
    "More XOR was burned than minted.":
      "Sono stati bruciati più XOR di quanti ne siano stati coniati.",
    "Minting and burning were equal.":
      "Le quantità coniate e bruciate sono uguali.",
  },
  "ja-JP": {
    "Previous quote": "変更前",
    Warning: "注意",
    Updated: "変更後",
    "Estimated balance after maximum debit":
      "上限額を引き落とした場合の予想残高",
    "Compare validators": "バリデーターを比較",
    "Close comparison": "比較を閉じる",
    "Compare two validators without changing your stake selection.":
      "ステーキング先の選択を変えずに、2つのバリデーターを比較できます。",
    "Daily net issuance": "1日あたりの純発行量",
    "Minted {minted} · burned {burned}": "発行量 {minted}・焼却量 {burned}",
    "Net issuance": "純発行量",
    "The bottom {population} of holders own {share} of the supply.":
      "保有量が少ない方から{population}の保有者が、総供給量の{share}を保有しています。",
    "More XOR was minted than burned.": "XORの発行量が焼却量を上回りました。",
    "More XOR was burned than minted.": "XORの焼却量が発行量を上回りました。",
    "Minting and burning were equal.": "発行量と焼却量は同じでした。",
  },
  "ko-KR": {
    "Previous quote": "변경 전",
    Warning: "경고",
    Updated: "변경 후",
    "Estimated balance after maximum debit": "최대 금액 출금 후 예상 잔액",
    "Compare validators": "검증인 비교",
    "Close comparison": "비교 닫기",
    "Compare two validators without changing your stake selection.":
      "스테이킹 대상은 그대로 두고 검증인 두 명을 비교하세요.",
    "Daily net issuance": "일일 순발행량",
    "Minted {minted} · burned {burned}": "발행 {minted} · 소각 {burned}",
    "Net issuance": "순발행량",
    "The bottom {population} of holders own {share} of the supply.":
      "보유량 하위 {population}에 해당하는 보유자가 전체 공급량의 {share}를 보유하고 있습니다.",
    "More XOR was minted than burned.": "XOR 발행량이 소각량보다 많았습니다.",
    "More XOR was burned than minted.": "XOR 소각량이 발행량보다 많았습니다.",
    "Minting and burning were equal.": "발행량과 소각량이 같았습니다.",
  },
  "ms-MY": {
    "Previous quote": "Anggaran terdahulu",
    Warning: "Amaran",
    Updated: "Dikemas kini",
    "Estimated balance after maximum debit":
      "Anggaran baki selepas debit maksimum",
    "Compare validators": "Bandingkan pengesah",
    "Close comparison": "Tutup perbandingan",
    "Compare two validators without changing your stake selection.":
      "Bandingkan dua pengesah tanpa mengubah pilihan staking anda.",
    "Daily net issuance": "Terbitan bersih harian",
    "Minted {minted} · burned {burned}": "Dicetak {minted} · dibakar {burned}",
    "Net issuance": "Terbitan bersih",
    "The bottom {population} of holders own {share} of the supply.":
      "{population} pemegang dengan baki terendah memiliki {share} daripada jumlah bekalan.",
    "More XOR was minted than burned.":
      "Lebih banyak XOR dicetak berbanding yang dibakar.",
    "More XOR was burned than minted.":
      "Lebih banyak XOR dibakar berbanding yang dicetak.",
    "Minting and burning were equal.":
      "Jumlah yang dicetak dan dibakar adalah sama.",
  },
  "nb-NO": {
    "Previous quote": "Forrige estimat",
    Warning: "Advarsel",
    Updated: "Oppdatert",
    "Estimated balance after maximum debit":
      "Anslått saldo etter maksimalt trekk",
    "Compare validators": "Sammenlign validatorer",
    "Close comparison": "Lukk sammenligning",
    "Compare two validators without changing your stake selection.":
      "Sammenlign to validatorer uten å endre valget for staking.",
    "Daily net issuance": "Daglig nettoutstedelse",
    "Minted {minted} · burned {burned}": "Utstedt {minted} · brent {burned}",
    "Net issuance": "Nettoutstedelse",
    "The bottom {population} of holders own {share} of the supply.":
      "De {population} av eierne med lavest saldo har {share} av den totale mengden.",
    "More XOR was minted than burned.":
      "Det ble utstedt mer XOR enn det ble brent.",
    "More XOR was burned than minted.":
      "Det ble brent mer XOR enn det ble utstedt.",
    "Minting and burning were equal.": "Like mye ble utstedt og brent.",
  },
  "nl-NL": {
    "Previous quote": "Vorige schatting",
    Warning: "Waarschuwing",
    Updated: "Bijgewerkt",
    "Estimated balance after maximum debit":
      "Geschat saldo na maximale afschrijving",
    "Compare validators": "Validators vergelijken",
    "Close comparison": "Vergelijking sluiten",
    "Compare two validators without changing your stake selection.":
      "Vergelijk twee validators zonder je keuze voor staking te wijzigen.",
    "Daily net issuance": "Dagelijkse netto-uitgifte",
    "Minted {minted} · burned {burned}":
      "Aangemaakt {minted} · vernietigd {burned}",
    "Net issuance": "Netto-uitgifte",
    "The bottom {population} of holders own {share} of the supply.":
      "De {population} van de houders met de laagste saldi bezitten {share} van de voorraad.",
    "More XOR was minted than burned.":
      "Er is meer XOR aangemaakt dan vernietigd.",
    "More XOR was burned than minted.":
      "Er is meer XOR vernietigd dan aangemaakt.",
    "Minting and burning were equal.":
      "Er is evenveel aangemaakt als vernietigd.",
  },
  "pl-PL": {
    "Previous quote": "Poprzednia wycena",
    Warning: "Ostrzeżenie",
    Updated: "Po zmianie",
    "Estimated balance after maximum debit":
      "Szacowane saldo po maksymalnym obciążeniu",
    "Compare validators": "Porównaj walidatorów",
    "Close comparison": "Zamknij porównanie",
    "Compare two validators without changing your stake selection.":
      "Porównaj dwóch walidatorów bez zmiany wyboru do stakingu.",
    "Daily net issuance": "Dzienna emisja netto",
    "Minted {minted} · burned {burned}":
      "Utworzono {minted} · spalono {burned}",
    "Net issuance": "Emisja netto",
    "The bottom {population} of holders own {share} of the supply.":
      "Posiadacze o najniższych saldach ({population}) mają {share} całkowitej podaży.",
    "More XOR was minted than burned.": "Utworzono więcej XOR, niż spalono.",
    "More XOR was burned than minted.": "Spalono więcej XOR, niż utworzono.",
    "Minting and burning were equal.": "Utworzono i spalono tę samą ilość.",
  },
  "pt-PT": {
    "Previous quote": "Estimativa anterior",
    Warning: "Aviso",
    Updated: "Atualizado",
    "Estimated balance after maximum debit":
      "Saldo estimado após o débito máximo",
    "Compare validators": "Comparar validadores",
    "Close comparison": "Fechar comparação",
    "Compare two validators without changing your stake selection.":
      "Compare dois validadores sem alterar a seleção para staking.",
    "Daily net issuance": "Emissão líquida diária",
    "Minted {minted} · burned {burned}": "Emitido {minted} · queimado {burned}",
    "Net issuance": "Emissão líquida",
    "The bottom {population} of holders own {share} of the supply.":
      "Os {population} dos detentores com saldos mais baixos possuem {share} da oferta.",
    "More XOR was minted than burned.":
      "Foram emitidos mais XOR do que queimados.",
    "More XOR was burned than minted.":
      "Foram queimados mais XOR do que emitidos.",
    "Minting and burning were equal.":
      "As quantidades emitidas e queimadas foram iguais.",
  },
  "ru-RU": {
    "Previous quote": "До изменения",
    Warning: "Предупреждение",
    Updated: "После изменения",
    "Estimated balance after maximum debit":
      "Расчётный баланс после максимального списания",
    "Compare validators": "Сравнить валидаторов",
    "Close comparison": "Закрыть сравнение",
    "Compare two validators without changing your stake selection.":
      "Сравните двух валидаторов, не меняя выбор для стейкинга.",
    "Daily net issuance": "Чистая эмиссия за сутки",
    "Minted {minted} · burned {burned}": "Выпущено {minted} · сожжено {burned}",
    "Net issuance": "Чистая эмиссия",
    "The bottom {population} of holders own {share} of the supply.":
      "Держателям с наименьшими балансами ({population}) принадлежит {share} общего объёма.",
    "More XOR was minted than burned.": "Выпущено больше XOR, чем сожжено.",
    "More XOR was burned than minted.": "Сожжено больше XOR, чем выпущено.",
    "Minting and burning were equal.": "Объёмы выпуска и сжигания равны.",
  },
  "sl-SI": {
    "Previous quote": "Prejšnja ocena",
    Warning: "Opozorilo",
    Updated: "Posodobljeno",
    "Estimated balance after maximum debit":
      "Ocenjeno stanje po največji obremenitvi",
    "Compare validators": "Primerjaj validatorje",
    "Close comparison": "Zapri primerjavo",
    "Compare two validators without changing your stake selection.":
      "Primerjajte dva validatorja, ne da bi spremenili izbiro za zastavljanje.",
    "Daily net issuance": "Dnevna neto izdaja",
    "Minted {minted} · burned {burned}": "Izdano {minted} · sežgano {burned}",
    "Net issuance": "Neto izdaja",
    "The bottom {population} of holders own {share} of the supply.":
      "Imetniki z najnižjimi stanji ({population}) imajo v lasti {share} celotne ponudbe.",
    "More XOR was minted than burned.": "Izdanih je bilo več XOR kot sežganih.",
    "More XOR was burned than minted.": "Sežganih je bilo več XOR kot izdanih.",
    "Minting and burning were equal.": "Izdani in sežgani količini sta enaki.",
  },
  "sr-RS": {
    "Previous quote": "Претходна процена",
    Warning: "Упозорење",
    Updated: "Ажурирано",
    "Estimated balance after maximum debit":
      "Процењено стање после максималног задужења",
    "Compare validators": "Упореди валидаторе",
    "Close comparison": "Затвори поређење",
    "Compare two validators without changing your stake selection.":
      "Упоредите два валидатора без промене избора за улагање.",
    "Daily net issuance": "Дневна нето емисија",
    "Minted {minted} · burned {burned}": "Издато {minted} · спаљено {burned}",
    "Net issuance": "Нето емисија",
    "The bottom {population} of holders own {share} of the supply.":
      "Власници са најмањим салдима ({population}) поседују {share} укупне понуде.",
    "More XOR was minted than burned.":
      "Издато је више XOR него што је спаљено.",
    "More XOR was burned than minted.":
      "Спаљено је више XOR него што је издато.",
    "Minting and burning were equal.": "Издате и спаљене количине су једнаке.",
  },
  "tr-TR": {
    "Previous quote": "Önceki tahmin",
    Warning: "Uyarı",
    Updated: "Güncel",
    "Estimated balance after maximum debit":
      "En yüksek kesinti sonrası tahmini bakiye",
    "Compare validators": "Doğrulayıcıları karşılaştır",
    "Close comparison": "Karşılaştırmayı kapat",
    "Compare two validators without changing your stake selection.":
      "Staking seçiminizi değiştirmeden iki doğrulayıcıyı karşılaştırın.",
    "Daily net issuance": "Günlük net ihraç",
    "Minted {minted} · burned {burned}": "Basılan {minted} · Yakılan {burned}",
    "Net issuance": "Net ihraç",
    "The bottom {population} of holders own {share} of the supply.":
      "Bakiyesi en düşük {population} oranındaki kullanıcılar toplam arzın {share} kadarını elinde tutuyor.",
    "More XOR was minted than burned.":
      "Basılan XOR miktarı yakılandan fazlaydı.",
    "More XOR was burned than minted.":
      "Yakılan XOR miktarı basılandan fazlaydı.",
    "Minting and burning were equal.": "Basılan ve yakılan miktarlar eşitti.",
  },
  "uk-UA": {
    "Previous quote": "До зміни",
    Warning: "Попередження",
    Updated: "Після зміни",
    "Estimated balance after maximum debit":
      "Орієнтовний баланс після максимального списання",
    "Compare validators": "Порівняти валідаторів",
    "Close comparison": "Закрити порівняння",
    "Compare two validators without changing your stake selection.":
      "Порівняйте двох валідаторів, не змінюючи вибір для стейкінгу.",
    "Daily net issuance": "Чиста емісія за добу",
    "Minted {minted} · burned {burned}": "Випущено {minted} · спалено {burned}",
    "Net issuance": "Чиста емісія",
    "The bottom {population} of holders own {share} of the supply.":
      "Власникам із найменшими балансами ({population}) належить {share} загального обсягу.",
    "More XOR was minted than burned.": "Випущено більше XOR, ніж спалено.",
    "More XOR was burned than minted.": "Спалено більше XOR, ніж випущено.",
    "Minting and burning were equal.": "Обсяги випуску та спалювання однакові.",
  },
  "ur-PK": {
    "Previous quote": "پچھلا تخمینہ",
    Warning: "انتباہ",
    Updated: "تبدیلی کے بعد",
    "Estimated balance after maximum debit":
      "زیادہ سے زیادہ کٹوتی کے بعد متوقع بیلنس",
    "Compare validators": "تصدیق کنندگان کا موازنہ کریں",
    "Close comparison": "موازنہ بند کریں",
    "Compare two validators without changing your stake selection.":
      "اسٹیکنگ کے لیے اپنا انتخاب بدلے بغیر دو تصدیق کنندگان کا موازنہ کریں۔",
    "Daily net issuance": "روزانہ خالص اجرا",
    "Minted {minted} · burned {burned}":
      "{minted} منٹ کیے گئے · {burned} برن کیے گئے",
    "Net issuance": "خالص اجرا",
    "The bottom {population} of holders own {share} of the supply.":
      "سب سے کم بیلنس والے {population} ہولڈرز کے پاس کل رسد کا {share} ہے۔",
    "More XOR was minted than burned.":
      "برن کیے گئے XOR سے زیادہ XOR منٹ کیے گئے۔",
    "More XOR was burned than minted.":
      "منٹ کیے گئے XOR سے زیادہ XOR برن کیے گئے۔",
    "Minting and burning were equal.": "منٹ اور برن کی گئی مقدار برابر تھی۔",
  },
  "vi-VN": {
    "Previous quote": "Ước tính trước",
    Warning: "Cảnh báo",
    Updated: "Đã cập nhật",
    "Estimated balance after maximum debit":
      "Số dư ước tính sau khi trừ số tiền tối đa",
    "Compare validators": "So sánh trình xác thực",
    "Close comparison": "Đóng bảng so sánh",
    "Compare two validators without changing your stake selection.":
      "So sánh hai trình xác thực mà không thay đổi lựa chọn staking của bạn.",
    "Daily net issuance": "Lượng phát hành ròng hằng ngày",
    "Minted {minted} · burned {burned}": "Đã đúc {minted} · đã đốt {burned}",
    "Net issuance": "Lượng phát hành ròng",
    "The bottom {population} of holders own {share} of the supply.":
      "{population} người nắm giữ có số dư thấp nhất sở hữu {share} tổng cung.",
    "More XOR was minted than burned.":
      "Lượng XOR được đúc lớn hơn lượng bị đốt.",
    "More XOR was burned than minted.":
      "Lượng XOR bị đốt lớn hơn lượng được đúc.",
    "Minting and burning were equal.": "Lượng đúc và lượng đốt bằng nhau.",
  },
  "zh-CN": {
    "Previous quote": "更新前",
    Warning: "警告",
    Updated: "更新后",
    "Estimated balance after maximum debit": "按上限扣款后的预计余额",
    "Compare validators": "比较验证器",
    "Close comparison": "关闭比较",
    "Compare two validators without changing your stake selection.":
      "比较两个验证器，不会更改你选择的质押对象。",
    "Daily net issuance": "每日净发行量",
    "Minted {minted} · burned {burned}": "铸造 {minted} · 销毁 {burned}",
    "Net issuance": "净发行量",
    "The bottom {population} of holders own {share} of the supply.":
      "按持有量从低到高排列，前 {population} 的持有者拥有总供应量的 {share}。",
    "More XOR was minted than burned.": "XOR 铸造量高于销毁量。",
    "More XOR was burned than minted.": "XOR 销毁量高于铸造量。",
    "Minting and burning were equal.": "铸造量与销毁量相同。",
  },
  "zh-TW": {
    "Previous quote": "更新前",
    Warning: "警告",
    Updated: "更新後",
    "Estimated balance after maximum debit": "按上限扣款後的預估餘額",
    "Compare validators": "比較驗證器",
    "Close comparison": "關閉比較",
    "Compare two validators without changing your stake selection.":
      "比較兩個驗證器，不會變更你選擇的質押對象。",
    "Daily net issuance": "每日淨發行量",
    "Minted {minted} · burned {burned}": "鑄造 {minted} · 銷毀 {burned}",
    "Net issuance": "淨發行量",
    "The bottom {population} of holders own {share} of the supply.":
      "依持有量由低到高排序，前 {population} 的持有者擁有總供應量的 {share}。",
    "More XOR was minted than burned.": "XOR 鑄造量高於銷毀量。",
    "More XOR was burned than minted.": "XOR 銷毀量高於鑄造量。",
    "Minting and burning were equal.": "鑄造量與銷毀量相同。",
  },
} satisfies Record<ModernLocale, Table>;

const historicalSource: Partial<Table> = {
  "Previous quote": "Previous fee",
  "Compare validators": "Review two validators",
  "Close comparison": "Close review",
  "Compare two validators without changing your stake selection.":
    "Review two validators without change to your stake selection.",
  "The bottom {population} of holders own {share} of the supply.":
    "Holders with low balances {population} own {share} of the supply.",
  "Minting and burning were equal.": "Minted and burned equal.",
};
const historicalTable = (locale: "akk-Xsux" | "egy-Egyp") =>
  Object.fromEntries(
    keys.map((key) => [
      key,
      composeHistoricalTranslation(locale, historicalSource[key] ?? key),
    ]),
  ) as Table;

export const DECISION_TRANSLATIONS = {
  ...translations,
  "en-US": Object.fromEntries(keys.map((key) => [key, key])) as Table,
  "akk-Xsux": historicalTable("akk-Xsux"),
  "egy-Egyp": historicalTable("egy-Egyp"),
} satisfies Record<SupportedLocale, Table>;
