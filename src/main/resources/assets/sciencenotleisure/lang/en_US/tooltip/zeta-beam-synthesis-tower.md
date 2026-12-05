Bombards target materials with two particle beams to change their subatomic structure
{color_amount:8 independent workers} can run different recipes at the same time
Particles from all beam input hatches are stored by type in a shared buffer
Workers share a parallel limit of {color_parallel:1/4} of the {color_hatch:Parallel Controller Hatch} setting, rounded down
{hr}
Recipes consume items and fluids at startup and draw particles as they progress
Each worker needs {color_formula:parallels × 2^(voltage tier + 1)} C/s
Each worker holds its parallels until it delivers all outputs
A {color_danger:power failure} aborts the affected worker's recipe. Consumed inputs are lost
