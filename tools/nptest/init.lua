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

-- LuaJIT's FFI on the 32-bit guest: quant.ew's own FFI modules, and the calling conventions through nsew_native.dll.
local ffi = require("ffi")
package.path = package.path .. ";./mods/quant.ew/NoitaPatcher/?/init.lua"
__nsew_path = "mods/quant.ew/NoitaPatcher/noitapatcher/nsew/"
check("ffi types are 32-bit", function()
	return ffi.abi("32bit") and ffi.sizeof("void*") == 4 and ffi.sizeof("long") == 4 and ffi.sizeof("size_t") == 4 and ffi.sizeof("wchar_t") == 2 and ffi.sizeof("long double") == 8
end)
check("ffi pointers", function()
	local a = ffi.new("int[4]", 1, 2, 3, 4)
	local p = ffi.cast("int*", a) + 2
	local s = ffi.new("struct { int* p; const char* s; void* n; }", p, "text", nil)
	local n = tonumber(ffi.cast("uintptr_t", p))
	return p[0] == 3 and p[-1] == 2 and p - a == 2 and s.p == p and ffi.string(s.s) == "text" and s.n == nil and ffi.cast("int*", n)[1] == 4
		and tostring(p):find(string.format("%x", n), 1, true) and n
end)
check("ffi.C", function()
	ffi.cdef("int atoi(const char*); double floor(double); size_t strlen(const char*); int no_such_function(void);")
	return ffi.C.atoi("-5") == -5 and ffi.C.floor(2.75) == 2 and ffi.C.strlen("four") == 4 and not pcall(function() return ffi.C.no_such_function end)
end)
check("a callback is a Lua error", function() local ok, e = pcall(ffi.cast, "int (*)(int)", function(x) return x end) ; return not ok and e end)
check("rect optimiser (nsew_native.dll)", function()
	local rect = require("noitapatcher.nsew.rect")
	local o = rect.Optimiser_new()
	o:submit(rect.Rectangle(0, 0, 10, 10)) ; o:submit(rect.Rectangle(10, 0, 20, 10)) ; o:submit(rect.Rectangle(5, 5, 15, 10))
	o:scan()
	local area, n = 0, 0
	for r in o:iterate() do area = area + r:area() ; n = n + 1 end
	return area == 200 and n .. " rectangles"
end)
check("ffi in a hot loop", function()
	local a, sum = ffi.new("int[256]"), 0
	for i = 0, 255 do a[i] = i end
	for k = 1, 200 do for i = 0, 255 do sum = sum + a[i] end end
	local x = 0
	for i = 1, 10000 do x = bit.bxor(x, i) end
	return sum == 200 * 32640 and x == 10000
end)
local ewext
check("require ewext", function()
	package.cpath = package.cpath .. ";./mods/quant.ew/?.dll"
	ewext = require("ewext")
	local n = 0
	for _ in pairs(ewext) do n = n + 1 end
	return n > 10 and n .. " functions"
end)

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
		check("world_ffi: cells around the player", function()
			local world_ffi = require("noitapatcher.nsew.world_ffi")
			local map = world_ffi.get_grid_world().vtable.get_chunk_map(world_ffi.get_grid_world())
			local x, y = EntityGetTransform(player)
			x, y = math.floor(x), math.floor(y)
			local count, names = 0, {}
			for cy = y - 40, y + 40 do
				for cx = x - 40, x + 40 do
					if world_ffi.chunk_loaded(map, cx, cy) then
						local cell = world_ffi.get_cell(map, cx, cy)[0]
						if cell ~= nil then
							count = count + 1
							local id = world_ffi.get_material_id(cell.vtable.get_material(cell))
							names[CellFactory_GetName(id)] = true
						end
					end
				end
			end
			local t = {}
			for k in pairs(names) do t[#t + 1] = k end
			table.sort(t)
			return count > 100 and count .. " cells of " .. table.concat(t, " ")
		end)
		check("world: encode and decode an area", function()
			local world_ffi, world = require("noitapatcher.nsew.world_ffi"), require("noitapatcher.nsew.world")
			local gw = world_ffi.get_grid_world()
			local map = gw.vtable.get_chunk_map(gw)
			local x, y = EntityGetTransform(player)
			x, y = math.floor(x), math.floor(y)
			local a = world.encode_area(map, x - 60, y - 20, x + 60, y + 60)
			local before = ffi.string(ffi.cast("char*", a), world.encoded_size(a))
			world.decode(gw, a.header, a.pixel_runs)
			local b = world.encode_area(map, x - 60, y - 20, x + 60, y + 60)
			return before == ffi.string(ffi.cast("char*", b), world.encoded_size(b)) and a.header.pixel_run_count .. " runs"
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
