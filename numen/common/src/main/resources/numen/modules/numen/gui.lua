-- The window you have open: a Window's methods are the numen.gui functions, so w:put("minecraft:coal", 8) is
-- numen.gui.put("minecraft:coal", 8). They act on the window open now, the one numen.gui.view() reads.
local M = {}

---@class Window
M.Window = {}
M.Window.__index = M.Window

local function id(item)
  return item:find(":") and item or "minecraft:" .. item
end

---Open this container and verify its window really opened. A click on grass/air or an obstruction is an error, not an empty chest.
---@param pos Pos Container coordinates
---@return Window
function M.container(pos)
  local w = numen.use.block(pos)
  if not w or not w.slots or w.menu == "InventoryMenu" or not w.block then
    raise("failed", "container did not open; inventory contents unknown, not empty", nil, {target = pos})
  end
  local p = w.block.pos
  if not p or p.x ~= pos.x or p.y ~= pos.y or p.z ~= pos.z then
    numen.gui.close()
    raise("failed", "opened a different container; target inventory remains unknown", nil, {target = pos})
  end
  return w
end

---How many of item the window's own side holds (its container slots, not your inventory), counted in the open
---window now.
---@param item string
---@return integer
function M.count(item)
  local want, n = id(item), 0
  for _, s in ipairs(numen.gui.view().slots) do
    if s.side == "container" and s.item == want then
      n = n + s.count
    end
  end
  return n
end

---Put items of one kind from your inventory into this window: all of them, or count. Returns how many went in.
---@param item string
---@param count? integer
---@return integer
function M.Window:put(item, count)
  if count then
    return numen.gui.put(item, count)
  end
  return numen.gui.put(item)
end

---Take items of one kind out of this window into your inventory: all of them, or count. Returns how many came out.
---@param item string
---@param count? integer
---@return integer
function M.Window:take(item, count)
  if count then
    return numen.gui.take(item, count)
  end
  return numen.gui.take(item)
end

---Move items from slot from to slot to of this window; opts.count moves part of the stack.
---@param from integer
---@param to integer
---@param opts? table
function M.Window:move(from, to, opts)
  if opts then
    return numen.gui.move(from, to, opts)
  end
  return numen.gui.move(from, to)
end

---Shift-click a slot of this window: its whole stack goes to the other side.
---@param slot integer
function M.Window:quick(slot)
  return numen.gui.quick(slot)
end

---Choose an option in this window (an enchanting option, a stonecutter recipe, a loom pattern, a trade, a beacon's effects).
---@param option integer|string
---@param second? string
function M.Window:choose(option, second)
  if second then
    return numen.gui.choose(option, second)
  end
  return numen.gui.choose(option)
end

---Give the item in this anvil a new name.
---@param name string
function M.Window:rename(name)
  return numen.gui.rename(name)
end

---Turn this lectern to a page, counted from 1.
---@param page integer
function M.Window:page(page)
  return numen.gui.page(page)
end

---Switch a slot of this crafter on or off.
---@param slot integer
function M.Window:toggle(slot)
  return numen.gui.toggle(slot)
end

---Close this window.
function M.Window:close()
  return numen.gui.close()
end

return M
