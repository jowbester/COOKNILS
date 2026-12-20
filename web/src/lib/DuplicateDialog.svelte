<script lang="ts">
  import { openDraft } from './importing.ts'
  import Modal from './Modal.svelte'
  import { router } from './router.svelte.ts'
  import { store } from './store.svelte.ts'
  import type { ImportResult } from './types.ts'

  let { result, onclose }: { result: ImportResult; onclose: () => void } = $props()
  const existing = $derived(store.recipe(result.existingId))
</script>

<Modal title="Schon im Kochbuch" {onclose}>
  <p>Dieses Rezept ist schon gespeichert{existing ? `: „${existing.title}“` : ''}.</p>
  {#snippet actions()}
    <button class="btn text" onclick={() => openDraft(result.draft)}>Trotzdem neu anlegen</button>
    <button class="btn filled" onclick={() => router.go(`/recipe/${result.existingId}`, true)}>Öffnen</button>
  {/snippet}
</Modal>
