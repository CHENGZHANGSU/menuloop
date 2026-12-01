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
 * GET /api/recipes/history — recipes seen in past menus (D08 reuse).
 * @returns {Promise<{ items: Recipe[] }>}
 */
export function history() {
  return request.get('/recipes/history')
}

export default { listIngredients, list, create, update, history }
