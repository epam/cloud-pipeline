-- Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
--   http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.

-- Covers where validate_cookie.lua and maintenance_check_user.lua take the user's token from
-- (issue #5073): the "bearer" cookie, the "bearer" header and the "Authorization: Bearer" header.
-- The scripts are run as they are, with stubs in place of the "ngx" API, "resty.jwt" and the
-- "maintenance" module, so no nginx is needed.
--
-- Run with "luajit" (as OpenResty has it) or another Lua interpreter, from anywhere:
--   luajit deploy/docker/cp-edge/tests/test_bearer_token_sources.lua
-- test_bearer_token_sources.py runs it the same way. Exits with 1 if a test fails.

local this_dir = (arg and arg[0] or ""):match("^(.*)[/\\]") or "."
local cp_edge_dir = this_dir .. "/.."

local VALID = "valid-token"
local OTHER = "other-users-token"
local INVALID = "invalid-token"

-- resty.jwt stub: VALID belongs to "owner", OTHER to "stranger", anything else fails the signature check
local verified_tokens
package.loaded["resty.jwt"] = {
    verify = function(_, _, token, _)
        verified_tokens[#verified_tokens + 1] = token
        if token == VALID then
            return { verified = true, payload = { sub = "owner", roles = { "ROLE_USER" } } }
        elseif token == OTHER then
            return { verified = true, payload = { sub = "stranger", roles = { "ROLE_USER" } } }
        end
        return { verified = false, reason = "signature mismatch", payload = {} }
    end
}
package.loaded["resty.jwt-validators"] = { is_not_expired = function() return "not-expired" end }

-- maintenance module stub: VALID is an administrator's token
local admin_checked_tokens
package.loaded["maintenance"] = true
maintenance = {
    check_user_is_admin_cookie = function() return nil end,
    check_user_is_admin = function(token)
        admin_checked_tokens[#admin_checked_tokens + 1] = token
        return token == VALID
    end
}

local cert_path = os.tmpname()
local cert_file = assert(io.open(cert_path, "w"))
cert_file:write("public-key")
cert_file:close()

local real_getenv = os.getenv
os.getenv = function(name)
    if name == "JWT_PUB_KEY" then return cert_path end
    if name == "API" then return "https://api.example.com/restapi/" end
    if name == "CP_API_SRV_SAML_ALLOW_ANONYMOUS_USER" then return nil end
    return real_getenv(name)
end

local EXIT = {}

-- Runs a script under a fresh ngx stub; returns what the script did
local function run(script, vars)
    verified_tokens = {}
    admin_checked_tokens = {}
    local result = { logs = {}, request_headers = {}, response_headers = {} }
    local var = {
        route_location_root = "/pipeline-1-8080/",
        request_uri = "/pipeline-1-8080/",
        username = "owner",
        http_host = "edge.example.com",
        scheme = "https",
        maintenance = "on",
    }
    for k, v in pairs(vars or {}) do var[k] = v end
    ngx = {
        var = var,
        header = result.response_headers,
        status = 200,
        WARN = "warn",
        HTTP_UNAUTHORIZED = 401,
        log = function(_, ...)
            result.logs[#result.logs + 1] = table.concat({ ... })
        end,
        exit = function(code)
            result.exit = code
            error(EXIT)
        end,
        redirect = function(uri)
            result.redirect = uri
            error(EXIT)
        end,
        say = function(body) result.body = body end,
        escape_uri = function(s) return s end,
        req = {
            set_header = function(name, value) result.request_headers[name] = value end,
            read_body = function() end,
            get_post_args = function() return nil end,
        },
    }
    local chunk = assert(loadfile(cp_edge_dir .. "/" .. script))
    local ok, ret = pcall(chunk)
    if not ok and ret ~= EXIT then
        error(ret, 0)
    end
    result.ret = ok and ret or nil
    result.verified_tokens = verified_tokens
    result.admin_checked_tokens = admin_checked_tokens
    return result
end

local function assert_equal(expected, actual, what)
    if expected ~= actual then
        error(string.format("%s: expected %s, got %s", what, tostring(expected), tostring(actual)), 2)
    end
end

local tests = {}
local function test(name, fn) tests[#tests + 1] = { name = name, fn = fn } end

-- validate_cookie.lua

local function assert_authenticated(r, token)
    assert_equal(nil, r.exit, "exit code")
    assert_equal(nil, r.redirect, "redirect")
    assert_equal(1, #r.verified_tokens, "verified tokens count")
    assert_equal(token, r.verified_tokens[1], "verified token")
    assert_equal("owner", r.request_headers["X-Auth-User"], "X-Auth-User")
end

test("validate_cookie: the bearer cookie authenticates", function()
    assert_authenticated(run("validate_cookie.lua", { cookie_bearer = VALID }), VALID)
end)

test("validate_cookie: the bearer header authenticates", function()
    assert_authenticated(run("validate_cookie.lua", { http_bearer = VALID }), VALID)
end)

test("validate_cookie: the Authorization Bearer header authenticates", function()
    local r = run("validate_cookie.lua", { http_authorization = "Bearer " .. VALID })
    assert_authenticated(r, VALID)
    assert_equal(nil, r.response_headers["Set-Cookie"], "Set-Cookie")
end)

test("validate_cookie: the Authorization scheme is case-insensitive and spaces around are ignored", function()
    assert_authenticated(run("validate_cookie.lua", { http_authorization = "bEaReR " .. VALID }), VALID)
    assert_authenticated(run("validate_cookie.lua", { http_authorization = "  bearer   " .. VALID .. "  " }), VALID)
end)

test("validate_cookie: the bearer cookie is taken before the headers", function()
    assert_authenticated(run("validate_cookie.lua", {
        cookie_bearer = VALID, http_bearer = OTHER, http_authorization = "Bearer " .. OTHER }), VALID)
end)

test("validate_cookie: the bearer header is taken before Authorization", function()
    assert_authenticated(run("validate_cookie.lua", {
        http_bearer = VALID, http_authorization = "Bearer " .. OTHER }), VALID)
end)

test("validate_cookie: an invalid Authorization Bearer token is refused with 401", function()
    local r = run("validate_cookie.lua", { http_authorization = "Bearer " .. INVALID })
    assert_equal(401, r.exit, "exit code")
    assert_equal(INVALID, r.verified_tokens[1], "verified token")
    assert_equal(nil, r.request_headers["X-Auth-User"], "X-Auth-User")
end)

test("validate_cookie: an Authorization Bearer token of a user without access is refused with 401", function()
    local r = run("validate_cookie.lua", { http_authorization = "Bearer " .. OTHER })
    assert_equal(401, r.exit, "exit code")
    assert_equal(nil, r.request_headers["X-Auth-User"], "X-Auth-User")
end)

test("validate_cookie: Authorization with another scheme or no token redirects to sign in", function()
    for _, value in ipairs({ "Basic dXNlcjpwYXNz", "Bearer", "Bearer ", "Bearer a b", "Token " .. VALID }) do
        local r = run("validate_cookie.lua", { http_authorization = value })
        assert_equal(0, #r.verified_tokens, "verified tokens count for '" .. value .. "'")
        assert_equal("https://api.example.com/restapi/route?url=https://edge.example.com/pipeline-1-8080/&type=FORM",
                r.redirect, "redirect for '" .. value .. "'")
    end
end)

test("validate_cookie: no token redirects to sign in", function()
    local r = run("validate_cookie.lua", {})
    assert_equal(0, #r.verified_tokens, "verified tokens count")
    assert_equal("https://api.example.com/restapi/route?url=https://edge.example.com/pipeline-1-8080/&type=FORM",
            r.redirect, "redirect")
end)

-- maintenance_check_user.lua

test("maintenance_check_user: the Authorization Bearer token is checked and not logged", function()
    local r = run("maintenance_check_user.lua", { http_authorization = "Bearer " .. VALID })
    assert_equal("allow", r.ret, "result")
    assert_equal(VALID, r.admin_checked_tokens[1], "checked token")
    for _, line in ipairs(r.logs) do
        if line:find(VALID, 1, true) then
            error("the token is in the log: " .. line)
        end
    end
end)

test("maintenance_check_user: the bearer cookie is taken before Authorization", function()
    local r = run("maintenance_check_user.lua", { cookie_bearer = VALID, http_authorization = "Bearer " .. OTHER })
    assert_equal("allow", r.ret, "result")
    assert_equal(VALID, r.admin_checked_tokens[1], "checked token")
end)

test("maintenance_check_user: no token redirects to sign in", function()
    local r = run("maintenance_check_user.lua", {})
    assert_equal("redirect", r.ret, "result")
    assert_equal(0, #r.admin_checked_tokens, "checked tokens count")
end)

local failed = 0
for _, t in ipairs(tests) do
    local ok, err = pcall(t.fn)
    if ok then
        print("ok   - " .. t.name)
    else
        failed = failed + 1
        print("FAIL - " .. t.name .. ": " .. tostring(err))
    end
end
os.remove(cert_path)
print(string.format("%d tests, %d failed", #tests, failed))
os.exit(failed == 0 and 0 or 1)
