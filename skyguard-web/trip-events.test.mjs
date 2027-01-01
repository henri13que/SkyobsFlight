import test from 'node:test'
import assert from 'node:assert/strict'
import {
  decodeQuotedPrintable,
  decodeEmlToHtmlOrText,
  parseJsonLdReservations,
  parseHeuristicText,
  parseTripDocument,
  tripEventNights,
  summarizeTripLedger,
  sanitizeTripCardLabel,
  sanitizeTripExternalUrl,
  sanitizeTripEvent,
  hasValidTripDocSignature,
  parseShareFraction,
  TRIP_EVENT_KINDS,
  TRIP_BOOKING_STATUSES,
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

test('Phase 2 (4.0.47): round-the-world trip ledger calculates paid, due+3%FX, shares, overlapping peak deposit holds, deadlines, and excludes cancelled', async () => {
  const events = [
    {
      id: 'ist', kind: 'hotel', title: 'Hampton Istanbul', startDate: '2027-03-04', endDate: '2027-03-05',
      bookingStatus: 'pay_later', priceAmount: 41.63, mandatoryFee: 1, currency: 'EUR',
      freeCancelUntil: '2027-03-03', cardLabel: 'Main', externalUrl: 'https://www.hilton.com/booking/1',
    },
    {
      id: 'mel', kind: 'hotel', title: 'Next Hotel Melbourne', startDate: '2027-03-08', endDate: '2027-03-09',
      bookingStatus: 'pay_later', priceAmount: 359, currency: 'AUD', personalShare: parseShareFraction('1/4'), shareLabel: '1/4',
      depositHold: 150,
    },
    {
      id: 'ctu-cancelled', kind: 'hotel', title: 'Hilton Kuanzhai (cancelled)', startDate: '2027-03-05', endDate: '2027-03-06',
      bookingStatus: 'cancelled', priceAmount: 184.23, currency: 'CNY', depositHold: 500, freeCancelUntil: '2027-03-04',
    },
    {
      id: 'sf', kind: 'hotel', title: 'YOTEL San Francisco', startDate: '2027-03-17', endDate: '2027-03-18',
      bookingStatus: 'pay_later', priceAmount: 128.01, mandatoryFee: 35, currency: 'USD', depositHold: 100,
    },
    {
      id: 'lax', kind: 'hotel', title: 'Hampton LAX', startDate: '2027-03-18', endDate: '2027-03-19',
      bookingStatus: 'pay_later', priceAmount: 86, currency: 'USD', depositHold: 100,
    },
    {
      id: 'hollywood', kind: 'hotel', title: 'Hollywood Walk of Fame', startDate: '2027-03-19', endDate: '2027-03-20',
      bookingStatus: 'paid', priceAmount: 64.19, currency: 'USD', depositHold: 100,
    },
  ]

  const ledger = summarizeTripLedger(events, '2027-03-01', 3)
  assert.equal(ledger.activeCount, 5)
  assert.equal(ledger.inactiveCount, 1)
  assert.equal(ledger.paidByCurrency.USD, 64.19)
  assert.equal(ledger.dueByCurrency.EUR, 42.63)
  assert.equal(ledger.dueWithBufferByCurrency.EUR, 43.91)
  assert.equal(ledger.dueByCurrency.AUD, 89.75)
  assert.equal(ledger.dueByCurrency.USD, 249.01)
  assert.equal(ledger.dueByCurrency.CNY, undefined)
  assert.equal(ledger.depositSumByCurrency.USD, 300)
  // SF (17..18) & LAX (18..19) overlap on Mar 18 -> peak concurrent USD hold = 200
  assert.equal(ledger.depositPeakByCurrency.USD, 200)
  assert.equal(ledger.depositSumByCurrency.CNY, undefined)
  assert.equal(ledger.deadlines.length, 1)
  assert.equal(ledger.deadlines[0].eventId, 'ist')
  assert.equal(ledger.deadlines[0].daysLeft, 2)
  assert.equal(ledger.deadlines[0].urgent, true)

  // Security & hygiene helpers
  assert.equal(sanitizeTripCardLabel('Депозитная'), 'Депозитная')
  assert.equal(sanitizeTripCardLabel('4111 1111 1111 1111'), null)
  assert.equal(sanitizeTripExternalUrl('https://www.hilton.com/x'), 'https://www.hilton.com/x')
  assert.equal(sanitizeTripExternalUrl('javascript:alert(1)'), null)
  assert.equal(sanitizeTripExternalUrl('http://insecure.example'), null)
  assert.equal(parseShareFraction('1/4'), 0.25)
  assert.equal(parseShareFraction('50%'), 0.5)
  assert.equal(parseShareFraction('3/2'), null)

  // Encrypted .skyobs-wallet backup preserves all Phase 2 fields
  const bytes = await encodeWalletBackup({ tripEvents: [events[0], events[1]] }, 'skyobs-rtw-passphrase-2027')
  const back = await decodeWalletBackup(bytes, 'skyobs-rtw-passphrase-2027')
  assert.equal(back.tripEvents[0].bookingStatus, 'pay_later')
  assert.equal(back.tripEvents[0].mandatoryFee, 1)
  assert.equal(back.tripEvents[0].freeCancelUntil, '2027-03-03')
  assert.equal(back.tripEvents[0].externalUrl, 'https://www.hilton.com/booking/1')
  assert.equal(back.tripEvents[1].personalShare, 0.25)
  assert.equal(back.tripEvents[1].depositHold, 150)

  // Image files do not fail parser (attached directly as screenshots)
  assert.deepEqual(parseTripDocument(new Uint8Array([0x89, 0x50, 0x4e, 0x47]), 'hilton.png', 'image/png'), [])

  // All 10 languages cover Phase 2 status & ledger phrases
  assert.equal(TRIP_BOOKING_STATUSES.length, 5)
  for (const lang of SUPPORTED_LANGS) {
    for (const [ru, en] of [
      ['Бюджет, депозиты и отмены', 'Budget, deposits & cancellations'],
      ['Оплата на месте', 'Pay at property'],
      ['Скриншот', 'Screenshot'],
      ['Изменить бронь', 'Edit booking'],
    ]) {
      const val = tr(ru, en, lang)
      assert.ok(val && val.length > 0, `${lang}: ${en}`)
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
        assert.doesNotMatch(val, /[А-Яа-яЁё]/, `stray Cyrillic in ${lang}: ${val}`)
      }
    }
  }
})

test('4.0.49 Codex audit fixes: Unicode cardLabel, backup sanitization, half-up rounding + unrounded FX, invalid calendar date & magic bytes', async () => {
  // P0-01: fullwidth Unicode digits blocked & backup decode sanitizes cardLabel + externalUrl
  assert.equal(sanitizeTripCardLabel('０１２３４５６７'), null)
  const dirtyBytes = await encodeWalletBackup({
    tripEvents: [{
      id: 'bad-1', kind: 'hotel', title: 'Test Hotel', startDate: '2027-03-10',
      cardLabel: '00000000', externalUrl: 'javascript:alert(1)', freeCancelUntil: '2027-02-30',
    }],
  }, 'skyobs-audit-passphrase-2027')
  const decoded = await decodeWalletBackup(dirtyBytes, 'skyobs-audit-passphrase-2027')
  assert.equal(decoded.tripEvents.length, 1)
  assert.equal(decoded.tripEvents[0].cardLabel, null)
  assert.equal(decoded.tripEvents[0].externalUrl, null)
  assert.equal(decoded.tripEvents[0].freeCancelUntil, null)

  // P1-09: exact half-up rounding, unrounded FX buffer & trimmed ' paid '
  const ledger = summarizeTripLedger([
    { id: 'e1', title: 'A', startDate: '2027-03-10', priceAmount: 0.50, personalShare: 1 / 3, currency: 'EUR', bookingStatus: 'pay_later' },
    { id: 'e2', title: 'B', startDate: '2027-03-10', priceAmount: 0.25, personalShare: 0.5, currency: 'USD', bookingStatus: ' paid ' },
  ], '2027-03-01', 3)
  assert.equal(ledger.dueByCurrency.EUR, 0.17)
  assert.equal(ledger.dueWithBufferByCurrency.EUR, 0.17)
  assert.equal(ledger.paidByCurrency.USD, 0.13)

  // P1-10: magic-byte validation for PNG/JPG/WebP/PDF
  assert.equal(hasValidTripDocSignature(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), 'shot.png', 'image/png'), true)
  assert.equal(hasValidTripDocSignature(new TextEncoder().encode('not a png'), 'shot.png', 'image/png'), false)
  assert.equal(hasValidTripDocSignature(new TextEncoder().encode('%PDF-1.7'), 'ticket.pdf', 'application/pdf'), true)
  assert.equal(hasValidTripDocSignature(new TextEncoder().encode('<html>'), 'ticket.pdf', 'application/pdf'), false)
})
