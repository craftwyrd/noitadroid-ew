-- Tests NoitaPatcher's real DLL, recompiled (tools/nptest.sh). Results go to nptest.txt in the game directory.
local file = io.open("nptest.txt", "a")
local function out(s) file:write(s, "\n") ; file:flush() end
local function check(name, f)
	local r = { pcall(f) }
	out((r[1] and r[2] ~= false and r[2] ~= nil and "ok   " or "FAIL ") .. name .. ": " .. tostring(r[2]) .. (r[3] ~= nil and " " .. tostring(r[3]) or ""))
end

package.cpath = package.cpath .. ";./mods/quant.ew/NoitaPatcher/?.dll"
package.path = package.path .. ";./mods/quant.ew/NoitaPatcher/?.lua"
check("missing module is a normal error", function()
	local ok, e = pcall(require, "no_such_module")
	return not ok and e:find("no file") and "yes"
end)
local np
check("require", function() np = require("noitapatcher") ; return type(np) end)
if not np then out("done") ; return end
check("GetVersionString", function() return np.GetVersionString() end)
check("bad argument is a Lua error", function() local ok, e = pcall(np.SetPauseState, "x") ; return not ok and e end)
check("GetGameModeCount", function() return np.GetGameModeCount(), np.GetGameModeName(0) end)
check("GetWorldInfo", function()
	local w = np.GetWorldInfo()
	local t = {}
	for k, v in pairs(w) do t[#t + 1] = k .. "=" .. tostring(v) end
	table.sort(t)
	return table.concat(t, " ")
end)
check("MagicNumbersGetList", function() return #np.MagicNumbersGetList() end)
check("InstallShootProjectileFiredCallbacks", function() np.InstallShootProjectileFiredCallbacks() ; return "called" end)
check("InstallDamageDetailsPatch", function() np.InstallDamageDetailsPatch() ; return "called" end)
check("EnableGameSimulatePausing", function() np.EnableGameSimulatePausing(false) ; return "called" end)
check("SilenceLogs", function() return np.SilenceLogs("Warning - streaming didn't find any chunks it could stream away...\n") end)

local crossed
check("CrossCallAdd", function() np.CrossCallAdd("nptest", function(a, b) crossed = tostring(a) .. "," .. tostring(b) ; return 42 end) ; return "called" end)

local fired, posted = 0, 0
function OnProjectileFired(shooter, projectile, rng, x, y, tx, ty) fired = fired + 1 ; if fired == 1 then out(string.format("     first shot: shooter %s projectile %s at %.0f,%.0f", tostring(shooter), tostring(projectile), x, y)) end end
function OnProjectileFiredPost() posted = posted + 1 end

local player, start
function OnPlayerSpawned(p)
	player, start = p, GameGetFrameNum()
	EntityAddComponent2(p, "LuaComponent", { script_source_file = "mods/nptest/files/cross.lua", execute_every_n_frame = 5 })
end
local copy, stop_at
function OnWorldPostUpdate()
	if not start then return end
	local n = GameGetFrameNum() - start
	if n == 20 then
		check("CrossCall from another Lua state", function() return crossed end)
		check("SerializeEntity", function()
			local e = EntityLoad("data/entities/animals/zombie_weak.xml", 300, -100)
			local s = np.SerializeEntity(e)
			copy = EntityCreateNew()
			np.DeserializeEntity(copy, s, 320, -100)
			local a, b = EntityGetFirstComponent(e, "DamageModelComponent"), EntityGetFirstComponent(copy, "DamageModelComponent")
			return #s > 1000 and ComponentGetValue2(a, "hp") == ComponentGetValue2(b, "hp") and #s, EntityGetName(copy) .. " hp " .. tostring(ComponentGetValue2(b, "hp"))
		end)
		check("UseItem", function()
			local inv = EntityGetFirstComponentIncludingDisabled(player, "Inventory2Component")
			local item = ComponentGetValue2(inv, "mActiveItem")
			local x, y = EntityGetTransform(player)
			np.UseItem(player, item, true, true, true, x, y, x + 100, y)
			return item
		end)
	elseif n == 40 then
		check("fire hook", function() return fired > 0 and fired == posted and fired end)
	elseif n == 60 then
		out("frames 60") ; out("done") ; start = nil
	end
end
