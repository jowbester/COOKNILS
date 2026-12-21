// Gleiche Fälle wie core/src/test/…/IngredientParserTest.kt, damit Web und App gleich rechnen.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { dateToEpochDay, hasExtra, scaleExtra, unsaturatedFat, epochDayToDate, extractLinks, formatAmount, formatIngredient, parseIngredient, perLabel, sourceName, splitSteps } from './format.ts'

const close = (a: number | null, b: number) => assert.ok(a !== null && Math.abs(a - b) < 0.001, `${a} != ${b}`)

test('einfache Gramm-Angabe', () => {
  const i = parseIngredient('200 g Mehl')
  close(i.amount, 200)
  assert.equal(i.unit, 'g')
  assert.equal(i.name, 'Mehl')
})

test('Einheit an der Zahl', () => {
  const i = parseIngredient('500ml Milch')
  close(i.amount, 500)
  assert.equal(i.unit, 'ml')
  assert.equal(i.name, 'Milch')
})

test('Brüche', () => {
  close(parseIngredient('½ TL Salz').amount, 0.5)
  close(parseIngredient('1 ½ EL Öl').amount, 1.5)
  close(parseIngredient('1 1/2 EL Öl').amount, 1.5)
  close(parseIngredient('1/2 Zitrone').amount, 0.5)
  close(parseIngredient('1,5 kg Kartoffeln').amount, 1.5)
})

test('Bereich und Präfix', () => {
  const i = parseIngredient('ca. 2-3 Zwiebeln')
  assert.equal(i.prefix, 'ca.')
  close(i.amount, 2)
  close(i.amountMax, 3)
  assert.equal(i.name, 'Zwiebeln')
  assert.equal(formatIngredient(i, 2), 'ca. 4–6 Zwiebeln')
})

test('ohne Menge und Überschrift', () => {
  const i = parseIngredient('Salz und Pfeffer')
  assert.equal(i.amount, null)
  assert.equal(formatIngredient(i, 2), 'Salz und Pfeffer')
  assert.ok(parseIngredient('Für den Teig:').isHeader)
})

test('Einheit mit Punkt', () => {
  const i = parseIngredient('1 Pck. Vanillezucker')
  assert.equal(i.unit, 'Pck.')
  assert.equal(i.name, 'Vanillezucker')
  assert.equal(formatIngredient(i, 2), '2 Pck. Vanillezucker')
})

test('Umrechnen', () => {
  assert.equal(formatIngredient(parseIngredient('200 g Mehl'), 1.5), '300 g Mehl')
  assert.equal(formatIngredient(parseIngredient('3 Zwiebeln'), 0.5), '1 ½ Zwiebeln')
  assert.equal(formatIngredient(parseIngredient('1 ½ TL Salz'), 0.5), '¾ TL Salz')
  assert.equal(formatIngredient(parseIngredient('200 g Mehl'), 1), '200 g Mehl')
})

test('Mengen formatieren', () => {
  assert.equal(formatAmount(333.3, 'g'), '335')
  assert.equal(formatAmount(6.6, 'g'), '7')
  assert.equal(formatAmount(1.25, 'kg'), '1,25')
  assert.equal(formatAmount(1 / 3), '⅓')
  assert.equal(formatAmount(1.98), '2')
  assert.equal(formatAmount(1.4), '1,4')
})

test('Quellen und Links', () => {
  assert.equal(sourceName('https://www.chefkoch.de/rezepte/1/x.html'), 'chefkoch.de')
  assert.equal(sourceName('Omas Backbuch, S. 12'), 'Omas Backbuch')
  assert.deepEqual(extractLinks('Schau: https://a.de/x. und https://b.de/y)'), ['https://a.de/x', 'https://b.de/y'])
})

test('Tage wie LocalDate.toEpochDay', () => {
  assert.equal(dateToEpochDay(new Date(2024, 0, 1)), 19723)
  assert.equal(epochDayToDate(19723).getDate(), 1)
})

test('splitSteps', () => {
  assert.deepEqual(splitSteps('a\nb'), ['a', 'b'])
  assert.deepEqual(splitSteps('a\nweiter\n\nb'), ['a weiter', 'b'])
  assert.deepEqual(splitSteps('  '), [])
})

test('perLabel', () => {
  assert.equal(perLabel('Portionen'), 'pro Portion')
  assert.equal(perLabel('Stück'), 'pro Stück')
})

test('weitere Nährwerte skalieren und ungesättigte Fette', () => {
  const x = { saturatedFat: 4, sugar: 10, fiber: null }
  assert.deepEqual(scaleExtra(x, 0.5), {
    saturatedFat: 2,
    monounsaturatedFat: null,
    polyunsaturatedFat: null,
    sugar: 5,
    fiber: null,
    salt: null,
  })
  assert.deepEqual(unsaturatedFat(x, 10), { value: 6, estimated: true })
  assert.deepEqual(unsaturatedFat({ monounsaturatedFat: 3, polyunsaturatedFat: 1, saturatedFat: 2 }, 10), { value: 4, estimated: false })
  assert.equal(unsaturatedFat({ sugar: 1 }, 10), null)
  assert.equal(hasExtra({ sugar: null }), false)
  assert.equal(hasExtra({ salt: 0 }), true)
})
