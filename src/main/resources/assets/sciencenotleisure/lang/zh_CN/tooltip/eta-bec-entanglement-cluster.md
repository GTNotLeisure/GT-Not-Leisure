将普通流体转化为纠缠凝聚态物质
{color_amount:{var:workers} 个独立线程}可同时处理不同配方
每批固定耗时 {color_time:{var:ticks} tick}，无法超频
所有线程共享输入功率和{color_hatch:并行控制仓}提供的{color_parallel:并行上限}
{hr}
配方开始时消耗原料，产物经{color_hatch:凝聚态物质仓}送入凝聚态网络
{color_danger:输出堵塞}时，线程保留所占并行，直到产物全部输出
{color_danger:跳电}会中止受影响线程的配方，已消耗的材料无法返还
