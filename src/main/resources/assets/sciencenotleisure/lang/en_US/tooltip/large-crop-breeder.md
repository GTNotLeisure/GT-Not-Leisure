Place an analyzed seed in an {white:input bus} to record its species and stats on the first scan. The seed is {green:not consumed} and can be removed after scanning
In old saves, right-click a crop with a green recovery hint in the Archive to reclaim one seed with its current stats, once per species
Select a target in the controller to breed it from archived parents, including intermediate generations
Newly bred species start at 1/1/1. Subsequent production uses their archived stats
Archived targets can produce seeds in breeding mode without a parent route, substrates or catalysts. The archive is retained
This also works for manually bred analyzed seeds. After improving a seed, switch back to breeding mode to output seeds with the updated stats
Seed improvement uses {white:{var:baseEu} EU/t}
Every {white:{var:washSeconds} seconds}, it picks one stat below 31: {green:{var:washUp}%} +1, {gray:{var:washSame}%} unchanged, {red:{var:washDown}%} -1
Place required substrates in an {white:input bus}; they are {green:not consumed}. Vanilla substrates need no item

Breeding grades 1–5 require {yellow:HV} / {dark_gray:EV} / {blue:IV} / {light_purple:LuV} / {aqua:ZPM}; check the GUI for each crop
Grade 1 takes {white:{var:firstSeconds} seconds}; each grade doubles the time. Higher voltage applies lossy overclocks
Starts with 1 parallel at {yellow:HV}; every {gold:two voltage tiers} doubles the parallel limit
Each parallel starts at {white:{var:baseEu} EU/t} and consumes {white:{var:fertilizer} L enriched fertilizer} per attempt

Default chances for grades 1–5 are 100% / 80% / 60% / 40% / 20%; each parallel rolls independently
Failed attempts still consume fertilizer and catalysts; substrates are always retained
