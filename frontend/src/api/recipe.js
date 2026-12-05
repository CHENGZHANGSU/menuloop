/**
 * Ingredient master data + recipe endpoints — contract 02 §D.
 *
 * `listIngredients` was added in contract v1.1: without it the client cannot
 * resolve an `ingredientId`, which blocks both the allergy multi-select (UI11)
 * and recipe ingredient editing. Master data is global (familyId is empty), so
 * there is no family scoping to apply here.
 */

import { request } from './http.js'

/**
 * @typedef {object} Ingredient
 * @property {string} id
 * @property {string} name
 * @property {string} category
 * @property {string} defaultUnit
 */

/**
 * @typedef {object} RecipeIngredient
 * @property {string} ingredientId
 * @property {string} ingredientName
 * @property {string} quantity   decimal STRING
 * @property {string} unit
 */

/**
 * @typedef {object} Recipe
 * @property {string} id
 * @property {string} name
 * @property {string|null} imageUrl
 * @property {string} description
 * @property {string[]} tags
 * @property {RecipeIngredient[]} ingredients
 */

/**
 * GET /api/ingredients — ingredient master data (contract v1.1).
 * @param {{ query?: string, page?: number, size?: number }} [params]
 * @returns {Promise<{ items: Ingredient[], page: number, size: number, total: number }>}
 */
export function listIngredients(params = {}) {
  return request.get('/ingredients', { params })
}

/**
 * GET /api/recipes
 * @param {{ query?: string, page?: number, size?: number }} [params]
 * @returns {Promise<{ items: Recipe[], page: number, size: number, total: number }>}
 */
export function list(params = {}) {
  return request.get('/recipes', { params })
}

/**
 * POST /api/recipes — ADMIN only.
 * @param {{ name: string, description?: string, tags?: string[], ingredients: Array<{ ingredientId: string, quantity: string, unit: string }> }} body
 * @returns {Promise<{ recipe: Recipe }>}
 */
export function create(body) {
  return request.post('/recipes', body)
}

/**
 * PUT /api/recipes/{recipeId} — ADMIN only.
 * @param {string} recipeId
 * @param {object} body
 * @returns {Promise<{ recipe: Recipe }>}
 */
export function update(recipeId, body) {
  return request.put(`/recipes/${encodeURIComponent(recipeId)}`, body)
}

/**
 * GET /api/recipes/history — recipes actually COOKED (completed meals from
 * confirmed menus, D08). Dish library's local section shows only these.
 * @returns {Promise<{ items: Recipe[] }>}
 */
export function history() {
  return request.get('/recipes/history')
}

/**
 * GET /api/recipes/online — TheMealDB search via the backend proxy (2026-12).
 * The backend NEVER 5xxs: network failure degrades to
 * `{online:false, items:[]}`; an empty query returns `{online:true, items:[]}`.
 * @param {{ query?: string }} [params]
 * @returns {Promise<{ online: boolean, source: string, items: Array<{ externalId: string, name: string, imageUrl: string, category: string, area: string, instructions: string, youtubeUrl: string }> }>}
 */
export function searchOnline(params = {}) {
  return request.get('/recipes/online', { params })
}

export default { listIngredients, list, create, update, history, searchOnline }
