/**
 * DEPRECATED ALIAS — do not add logic here.
 *
 * This file used to hold a bare `axios.create({ baseURL: '/api' })`. Once
 * `src/api/http.js` gained the interceptor stack (token injection, envelope
 * unwrapping, ApiError, 401 teardown), keeping two independent axios instances
 * alive became a real hazard: anything importing the old one would silently send
 * requests with no Authorization header and receive raw envelopes, producing 401s
 * that are very hard to trace back to a wrong import path.
 *
 * Resolution chosen: re-export the single instance rather than delete the file.
 *   - deleting it would break any import the UI phase has not migrated yet
 *   - re-exporting guarantees there is exactly ONE axios instance in the app
 *
 * A fresh audit shows nothing currently imports this file, so it is safe to
 * delete once the views are written against `api/http.js`.
 */

export { http as default, http, request, API_BASE_URL } from './http.js'
