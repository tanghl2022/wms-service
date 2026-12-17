# VCS-DEMO

独立 JDK 17 演练模块，不进入 wms-service 的构建和部署。运行 mvn test 验证回环鉴权和只读限制。用 Agent 项目 scripts/vcs-demo.py 一键启动，或在本目录设置独立随机 64 位十六进制 VCS_SIM_TOKEN 后运行 java src/main/java/demo/vcs/Simulator.java。VCS_SIM_PORT 默认为 8082。

设备、位置、任务和故障均为固定演练场景，采集时间按请求时刻模拟。E201 表示堆垛机定位异常，E301 表示输送线出口阻塞，编码不对应真实厂商。未连接 PLC、数据库和生产服务。不得将演练返回用于实际调度、故障诊断或真实作业归因。
