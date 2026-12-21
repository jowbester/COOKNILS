// Datenformat der Server-API – entspricht core/src/main/kotlin/de/hko/kochbuch/api/Api.kt

export interface User { id: number; name: string; admin: boolean }
export interface LoginResponse { user: User; token?: string | null }
export interface SetupState { needsSetup: boolean; version: string }

export interface Nutrition { kcal: number; protein: number; carbs: number; fat: number }
export interface NutritionGoal { kcal: number; proteinPct: number; carbsPct: number; fatPct: number }

export interface Recipe {
  id: string
  title: string
  description: string
  servings: number
  servingsLabel: string
  prepTime: string
  cookTime: string
  totalTime: string
  ingredients: string[]
  steps: string[]
  notes: string
  sourceUrl?: string | null
  imageFile?: string | null
  createdAt: number
  updatedAt: number
  nutrition?: Nutrition | null
  preferStatedNutrition: boolean
  categoryIds: number[]
  favorite: boolean
  effectiveNutrition?: Nutrition | null
}

export interface RecipeInput {
  title: string
  description: string
  servings: number
  servingsLabel: string
  prepTime: string
  cookTime: string
  totalTime: string
  ingredients: string[]
  steps: string[]
  notes: string
  sourceUrl?: string | null
  imageFile?: string | null
  imageUrl?: string | null
  categoryIds: number[]
  categoryNames?: string[]
  nutrition?: Nutrition | null
  favorite?: boolean | null
  baseUpdatedAt?: number | null
  createdAt?: number | null
}

export interface Category { id: number; name: string; position: number }
export interface PlanEntry { id: number; recipeId?: string | null; note: string; position: number }

export interface ShoppingRecipe { id: string; title: string; servings: number; defaultServings: number; servingsLabel: string }
export interface ShoppingItem { key: string; text: string; recipes: string[]; checked: boolean }
export interface ShoppingState { recipes: ShoppingRecipe[]; items: ShoppingItem[] }

export interface Food {
  id: number
  name: string
  brand: string
  barcode?: string | null
  /** custom, off (Open Food Facts) oder bls (Bundeslebensmittelschlüssel) */
  source: 'custom' | 'off' | 'bls' | string
  kcal100: number
  protein100: number
  carbs100: number
  fat100: number
  servingGrams?: number | null
  /** Weitere Nährwerte pro 100 g, soweit bekannt */
  extra100?: NutritionExtra | null
  /** Nutri-Score a–e */
  nutriScore?: string | null
  /** NOVA-Gruppe 1–4 (Verarbeitungsgrad) */
  nova?: number | null
  favorite: boolean
  lastUsed: number
  createdAt: number
  /** Schlüssel in der Quelldatenbank, z. B. BLS-Code */
  code?: string | null
}

export interface LogEntry {
  id: number
  day: number
  time: number
  name: string
  amount: number
  amountUnit: string
  kcal: number
  protein: number
  carbs: number
  fat: number
  foodId?: number | null
  recipeId?: string | null
  /** Weitere Nährwerte für die gegessene Menge */
  extra?: NutritionExtra | null
  nutriScore?: string | null
  nova?: number | null
  /** Name der Person, die den Eintrag für einen eingetragen hat */
  addedBy?: string | null
}

/** Menge (g oder % des Rezepts) für eine andere Person beim Mittracken */
export interface Portion {
  userId: number
  amount: number
}

/** Gramm; fehlend/null = unbekannt */
export interface NutritionExtra {
  saturatedFat?: number | null
  monounsaturatedFat?: number | null
  polyunsaturatedFat?: number | null
  sugar?: number | null
  fiber?: number | null
  salt?: number | null
}

export type NutrientLevel = 'low' | 'moderate' | 'high'

export interface FoodDetails {
  food: Food
  ingredients?: string | null
  allergens: string[]
  traces: string[]
  additives: string[]
  labels: string[]
  quantity?: string | null
  imageUrl?: string | null
  /** Schlüssel: fat, saturated-fat, sugars, salt */
  nutrientLevels: Record<string, NutrientLevel>
  url?: string | null
  fetchedAt: number
  message?: string | null
  /** NOVA-Gruppe von der KI geschätzt */
  novaEstimated?: boolean
}

export interface DayTotal { day: number; kcal: number; protein: number; carbs: number; fat: number }

export interface IngredientLink { food: Food; gramsPerUnit: number }
export interface IngredientInfo {
  index: number
  raw: string
  key: string
  isHeader: boolean
  amount?: number | null
  unit: string
  name: string
  link?: IngredientLink | null
  grams?: number | null
  nutrition?: Nutrition | null
  units: number
  gramsPerUnit?: number | null
}
export interface RecipeNutrition {
  perServing?: Nutrition | null
  computedPerServing?: Nutrition | null
  stated?: Nutrition | null
  preferStated: boolean
  mapped: number
  ingredientCount: number
  ingredients: IngredientInfo[]
}

export interface ImportResult { draft: RecipeInput; existingId?: string | null }
export interface BatchItem { label: string; status: 'WAITING' | 'RUNNING' | 'DONE' | 'SKIPPED' | 'FAILED'; message: string; recipeId?: string | null }
export interface BatchState { running: boolean; items: BatchItem[] }

export interface AiSettings { provider: string; apiKey: string; model: string; baseUrl: string; hasKey: boolean }
export interface AiProviderInfo { id: string; label: string; defaultBaseUrl: string; defaultModel: string; keyHint: string }
export interface MqttSettings {
  enabled: boolean
  server: string
  username: string
  password: string
  hasPassword: boolean
  lastSent: number
  lastOk: boolean
  lastMessage: string
}
export interface MqttSendResult { ok: boolean; message: string; time: number }
export interface BackupImportResult { added: number; updated: number; skipped: number; logEntries: number }

export interface IdResponse { id: string }
export interface ImageResponse { file: string }
