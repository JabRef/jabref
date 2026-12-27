function Link(link)
  if FORMAT == "plain" and pandoc.utils.stringify(link.content) ~= link.target:gsub("^mailto:", "") then
    link.content:extend({pandoc.Space(), pandoc.Str("(" .. link.target .. ")")})
  end
  return link
end

-- A two-column table of long URLs is hard to read in the narrow license pane.
function Table(tbl)
  if #tbl.colspecs ~= 2 then
    return tbl
  end
  local items = pandoc.List()
  for _, body in ipairs(tbl.bodies) do
    for _, row in ipairs(body.body) do
      local entry = pandoc.utils.blocks_to_inlines(row.cells[1].contents)
      entry:insert(pandoc.LineBreak())
      entry:extend(pandoc.utils.blocks_to_inlines(row.cells[2].contents))
      items:insert({pandoc.Plain(entry)})
    end
  end
  return pandoc.BulletList(items)
end
