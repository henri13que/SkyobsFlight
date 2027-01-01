import test from 'node:test'
import assert from 'node:assert/strict'
import {
  decodeQuotedPrintable,
  decodeEmlToHtmlOrText,
  parseJsonLdReservations,
  parseHeuristicText,
  parseTripDocument,
  tripEventNights,
  TRIP_EVENT_KINDS,
} from './trip-events.mjs'
import { encodeWalletBackup, decodeWalletBackup } from './skyobs-backup.mjs'
import { SUPPORTED_LANGS, tr } from './i18n.mjs'

test('parses schema.org LodgingReservation from HTML confirmation locally', () => {
  const html = `<html><head><script type="application/ld+json">{
    "@context":"http://schema.org",
    "@type":"LodgingReservation",
    "reservationNumber":"4829103847",
    "provider":{"@type":"Organization","name":"Booking.com"},
    "reservationFor":{
      "@type":"Hotel",
      "name":"Hotel Artemide",
      "address":{"@type":"PostalAddress","streetAddress":"Via Nazionale 22","addressLocality":"Rome","postalCode":"00184","addressCountry":"IT"},
      "geo":{"@type":"GeoCoordinates","latitude":41.9012,"longitude":12.4918}
    },
    "checkinTime":"2027-01-02T14:00:00+01:00",
    "checkoutTime":"2027-01-05T11:00:00+01:00",
    "lodgingUnitDescription":"Superior Double Room"
  }</script></head><body>Confirmation</body></html>`

  const events = parseTripDocument(html, 'booking-rome.html', 'text/html')
  assert.equal(events.length, 1)
  const ev = events[0]
  assert.equal(ev.kind, 'hotel')
  assert.equal(ev.title, 'Hotel Artemide')
  assert.equal(ev.startDate, '2027-01-02')
  assert.equal(ev.startTime, '14:00')
  assert.equal(ev.endDate, '2027-01-05')
  assert.equal(ev.endTime, '11:00')
  assert.equal(tripEventNights(ev), 3)
  assert.equal(ev.confirmationCode, '4829103847')
  assert.equal(ev.provider, 'Booking.com')
  assert.equal(ev.roomOrDetails, 'Superior Double Room')
  assert.equal(ev.city, 'Rome')
  assert.match(ev.address, /Via Nazionale 22/)
  assert.equal(ev.lat, 41.9012)
  assert.equal(ev.lon, 12.4918)
  assert.equal(ev.docFileName, 'booking-rome.html')
  assert.equal(ev.docMime, 'text/html')
})

test('decodes multipart EML with base64 HTML TrainReservation locally', () => {
  const innerHtml = `<html><body><script type="application/ld+json">{
    "@context":"https://schema.org",
    "@type":"TrainReservation",
    "reservationNumber":"FR9912AB",
    "provider":{"@type":"Organization","name":"Trenitalia"},
    "reservationFor":{
      "@type":"TrainTrip",
      "trainNumber":"Frecciarossa 9532",
      "departureStation":{"@type":"TrainStation","name":"Roma Termini"},
      "arrivalStation":{"@type":"TrainStation","name":"Milano Centrale"},
      "departureTime":"2027-01-05T12:10:00+01:00",
      "arrivalTime":"2027-01-05T15:09:00+01:00"
    },
    "reservedTicket":{"@type":"Ticket","ticketedSeat":{"@type":"Seat","seatSection":"4","seatNumber":"12A"}}
  }</script></body></html>`
  const b64 = Buffer.from(innerHtml, 'utf8').toString('base64')
  const eml = [
    'From: noreply@trenitalia.it',
    'Subject: Your Train Ticket',
    'MIME-Version: 1.0',
    'Content-Type: multipart/alternative; boundary="bnd42"',
    '',
    '--bnd42',
    'Content-Type: text/plain; charset=utf-8',
    '',
    'Plain summary',
    '--bnd42',
    'Content-Type: text/html; charset=utf-8',
    'Content-Transfer-Encoding: base64',
    '',
    b64,
    '--bnd42--',
  ].join('\r\n')

  const extracted = decodeEmlToHtmlOrText(eml)
  assert.ok(extracted.includes('TrainReservation'))
  const events = parseTripDocument(eml, 'ticket.eml', 'message/rfc822')
  assert.equal(events.length, 1)
  const ev = events[0]
  assert.equal(ev.kind, 'train')
  assert.equal(ev.fromStation, 'Roma Termini')
  assert.equal(ev.toStation, 'Milano Centrale')
  assert.equal(ev.trainNumber, 'Frecciarossa 9532')
  assert.equal(ev.coach, '4')
  assert.equal(ev.seat, '12A')
  assert.equal(ev.confirmationCode, 'FR9912AB')
  assert.equal(ev.startDate, '2027-01-05')
  assert.equal(ev.startTime, '12:10')
  assert.equal(ev.endTime, '15:09')
  assert.equal(ev.docMime, 'message/rfc822')
  assert.equal(tripEventNights(ev), null)
})

test('quoted-printable UTF-8 decoding and heuristic fallback work offline', () => {
  const qp = 'Hotel: Grand =D0=9E=D1=82=D0=B5=D0=BB=D1=8C\nCheck-in: 2027-02-10\nCheck-out: 2027-02-14\nConfirmation: BK9921\nAddress: Nevsky 10'
  const decoded = decodeQuotedPrintable(qp)
  assert.ok(decoded.includes('Отель'))
  assert.equal(parseJsonLdReservations(decoded).length, 0)
  const events = parseHeuristicText(decoded, 'hotel.html')
  assert.equal(events.length, 1)
  assert.equal(events[0].kind, 'hotel')
  assert.equal(events[0].startDate, '2027-02-10')
  assert.equal(events[0].endDate, '2027-02-14')
  assert.equal(tripEventNights(events[0]), 4)
  assert.equal(events[0].confirmationCode, 'BK9921')
})

test('encrypted .skyobs-wallet backup round-trips tripEvents and stays backward compatible', async () => {
  const ev = {
    id: 'ev-hotel-1',
    kind: 'hotel',
    title: 'Hotel Artemide',
    localTitle: 'Hotel Artemide Roma',
    startDate: '2027-01-02',
    endDate: '2027-01-05',
    city: 'Rome',
    address: 'Via Nazionale 22',
    lat: 41.9012,
    lon: 12.4918,
    confirmationCode: '4829103847',
    provider: 'Booking.com',
  }
  const bytes = await encodeWalletBackup({ tripEvents: [ev] }, 'skyobs-test-passphrase-2027')
  const back = await decodeWalletBackup(bytes, 'skyobs-test-passphrase-2027')
  assert.equal(back.tripEvents.length, 1)
  assert.equal(back.tripEvents[0].title, 'Hotel Artemide')
  assert.equal(back.tripEvents[0].confirmationCode, '4829103847')

  // Legacy backup without tripEvents field decodes to empty array
  const legacyBytes = await encodeWalletBackup({ baggageItems: [], loungeCards: [] }, 'skyobs-test-passphrase-2027')
  const legacyBack = await decodeWalletBackup(legacyBytes, 'skyobs-test-passphrase-2027')
  assert.deepEqual(legacyBack.tripEvents, [])
})

test('Wave 2 booking and codeshare phrases localize across all 10 languages', () => {
  assert.equal(TRIP_EVENT_KINDS.length, 7)
  const expectedVoucher = {
    ru: 'Ваучер', en: 'Voucher', de: 'Voucher', es: 'Bono',
    hr: 'Vaučer', bs: 'Vaučer', 'cnr-Latn': 'Vaučer', 'cnr-Cyrl': 'Ваучер', 'sr-Latn': 'Vaučer', sr: 'Ваучер',
  }
  const distinctKeys = [
    ['Отель / Поезд / Бронь', 'Hotel / Train / Booking'],
    ['Отели, поезда и брони', 'Trip bookings'],
    ['Таксисту', 'Show to taxi'],
    ['Выполняется %1$s', 'Operated by %1$s'],
  ]
  for (const lang of SUPPORTED_LANGS) {
    assert.equal(tr('Ваучер', 'Voucher', lang), expectedVoucher[lang], `Voucher mismatch for ${lang}`)
    for (const [ru, en] of distinctKeys) {
      const out = tr(ru, en, lang)
      assert.ok(out && out.length > 0, `empty translation for ${lang}: ${en}`)
      if (lang !== 'ru' && lang !== 'en') {
        assert.notEqual(out, ru, `${lang} fell back to RU for ${en}`)
        assert.notEqual(out, en, `${lang} fell back to EN for ${en}`)
      }
    }
  }
})
