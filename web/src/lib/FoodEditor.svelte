<script lang="ts">
  // Eigenes Lebensmittel anlegen oder ändern (Nährwerte pro 100 g).
  import { api, errorText } from './api.ts'
  import { inputText, parseDecimal } from './format.ts'
  import Modal from './Modal.svelte'
  import type { Food } from './types.ts'

  let {
    initial = null,
    initialName = '',
    initialBarcode = '',
    onclose,
    onsaved,
  }: {
    initial?: Food | null
    initialName?: string
    initialBarcode?: string
    onclose: () => void
    onsaved: (food: Food) => void
  } = $props()

  // svelte-ignore state_referenced_locally
  const start = initial
  // svelte-ignore state_referenced_locally
  let name = $state(start?.name ?? initialName)
  let brand = $state(start?.brand ?? '')
  let kcal = $state(inputText(start?.kcal100))
  let protein = $state(inputText(start?.protein100))
  let carbs = $state(inputText(start?.carbs100))
  let fat = $state(inputText(start?.fat100))
  let portion = $state(inputText(start?.servingGrams))
  // svelte-ignore state_referenced_locally
  let code = $state(start?.barcode ?? initialBarcode)
  let saving = $state(false)
  let error = $state('')

  const valid = $derived(name.trim() !== '' && parseDecimal(kcal) !== null)

  async function save() {
    if (!valid) return
    saving = true
    error = ''
    const food: Food = {
      id: start?.id ?? 0,
      name: name.trim(),
      brand: brand.trim(),
      barcode: code.replace(/\D/g, '') || null,
      source: start?.source ?? 'custom',
      kcal100: parseDecimal(kcal) ?? 0,
      protein100: parseDecimal(protein) ?? 0,
      carbs100: parseDecimal(carbs) ?? 0,
      fat100: parseDecimal(fat) ?? 0,
      servingGrams: parseDecimal(portion),
      favorite: start?.favorite ?? false,
      lastUsed: start?.lastUsed ?? 0,
      createdAt: start?.createdAt ?? Date.now(),
    }
    try {
      onsaved(await api.post<Food>('/api/foods', food))
    } catch (e) {
      error = errorText(e)
    } finally {
      saving = false
    }
  }
</script>

<Modal title={start ? 'Lebensmittel bearbeiten' : 'Eigenes Lebensmittel'} {onclose}>
  <div class="stack">
    <label class="field"><span>Name</span><input type="text" bind:value={name} /></label>
    <label class="field"><span>Marke (optional)</span><input type="text" bind:value={brand} /></label>
    <div class="label">Nährwerte pro 100 g</div>
    <div class="grid">
      <label class="field"><span>kcal</span><input type="text" inputmode="decimal" bind:value={kcal} /></label>
      <label class="field"><span>Eiweiß (g)</span><input type="text" inputmode="decimal" bind:value={protein} /></label>
      <label class="field"><span>Kohlenh. (g)</span><input type="text" inputmode="decimal" bind:value={carbs} /></label>
      <label class="field"><span>Fett (g)</span><input type="text" inputmode="decimal" bind:value={fat} /></label>
    </div>
    <label class="field"><span>Portion/Stück in g (optional)</span><input type="text" inputmode="decimal" bind:value={portion} /></label>
    <label class="field"><span>Barcode (optional)</span><input type="text" inputmode="numeric" bind:value={code} /></label>
    {#if error}<div class="error-card">{error}</div>{/if}
  </div>
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button class="btn text" disabled={!valid || saving} onclick={save}>Speichern</button>
  {/snippet}
</Modal>

<style>
  .label {
    font-weight: 600;
    font-size: 0.9rem;
  }
  .grid {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 8px;
    margin-top: 8px;
  }
</style>
