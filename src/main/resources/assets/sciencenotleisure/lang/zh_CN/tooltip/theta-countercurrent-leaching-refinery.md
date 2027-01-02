{aqua:{italic:自然不做徒劳之事，}}
{aqua:{italic:少即可成，多则徒劳。}}
{gold:五倍矿物产出！}
小数产出按材料独立累计至下批
基础耗时 {color_time:{var:seconds} 秒}，每并行耗电 {color_voltage:{var:eut_per_ore}} {color_tier:{EU/t}}
最多 {color_amount:{var:workers} 个线程}，单线程最高 {color_parallel:2,147,483,647} 并行
{hr}
{color_hatch:5 个输入仓}各对应一种指定流体
每停用硫酸、盐酸或氧气之一，产出倍率 {gold:-1}
每停用蒸馏水或润滑油之一，耗时{color_time:翻倍}
{hr}
内置离心与电解流程，逐级分解混合矿粉
矿石与矿粉共用输入总线，直接输入的矿粉仅进行分解
可在{white:过滤中间物}中标记保留的矿粉（默认黑名单）
余量矿粉缓存至下批，上限 {color_amount:{var:kinds} 种}
{color_danger:输出堵塞}时，线程保留产物与所占并行
{hr}
耗时取精炼与分解较长者，最低 {color_time:{var:minimum} 秒}
