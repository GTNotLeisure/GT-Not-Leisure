Batch-converts ordinary fluids into entangled condensate
{color_amount:{var:workers} independent workers} can run different recipes at the same time
Each batch takes {color_time:{var:seconds} s} by default and cannot be overclocked, but is affected by a {color_hatch:Configuration Maintenance Hatch}
All workers share the input power and the {color_parallel:parallel limit} ({color_parallel:1} by default; install a {color_hatch:Parallel Controller Hatch} to increase it)
{hr}
Recipes consume inputs at startup and send outputs to the condensate network through the {color_hatch:Condensate Hatch}
If the {color_danger:output is blocked}, the worker holds its parallels until all outputs are delivered
A {color_danger:power failure} aborts recipes on affected workers. Consumed inputs are lost
