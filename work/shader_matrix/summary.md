# client性能計測summary（生成ビュー）

<!-- GENERATED FILE: edit work/shader_matrix/matrix.csv and run python3 scripts/client_perf_matrix.py generate-summary -->

frame CSVは計測開始から全行を集計する。転移・幕の立ち上がりを逃さないため、shader切替後は待ってからF8を開始する。VRAMはGPU memory CSVの `Local Usage` max。空欄は未測定。

| run_id | gate | scene | shader | DH | perf status | fps mean/min | frame ms mean/p95/max | entities max | VRAM MiB max | visual | measured_on |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| t6_boss_off_dh-off | t6 | boss | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_boss_complementary_dh-off | t6 | boss | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_boss_bsl_dh-off | t6 | boss | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_boss_sildur_dh-off | t6 | boss | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_curtain_off_dh-off | t6 | curtain | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_curtain_complementary_dh-off | t6 | curtain | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_curtain_bsl_dh-off | t6 | curtain | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_curtain_sildur_dh-off | t6 | curtain | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_transfer_off_dh-off | t6 | transfer | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_transfer_complementary_dh-off | t6 | transfer | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_transfer_bsl_dh-off | t6 | transfer | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_transfer_sildur_dh-off | t6 | transfer | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_village_off_dh-off | t6 | village | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_village_complementary_dh-off | t6 | village | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_village_bsl_dh-off | t6 | village | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_village_sildur_dh-off | t6 | village | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| a7_vista_off_dh-off | a7 | vista | off | off | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_off_dh-on | a7 | vista | off | on | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_complementary_dh-off | a7 | vista | complementary | off | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_complementary_dh-on | a7 | vista | complementary | on | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_bsl_dh-off | a7 | vista | bsl | off | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_bsl_dh-on | a7 | vista | bsl | on | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_sildur_dh-off | a7 | vista | sildur | off | unmeasured |  |  |  |  | unmeasured |  |
| a7_vista_sildur_dh-on | a7 | vista | sildur | on | unmeasured |  |  |  |  | unmeasured |  |
| t6dh_boss_off_dh-on | t6dh | boss | off | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_boss_complementary_dh-on | t6dh | boss | complementary | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_boss_bsl_dh-on | t6dh | boss | bsl | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_boss_sildur_dh-on | t6dh | boss | sildur | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_curtain_off_dh-on | t6dh | curtain | off | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_curtain_complementary_dh-on | t6dh | curtain | complementary | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_curtain_bsl_dh-on | t6dh | curtain | bsl | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_curtain_sildur_dh-on | t6dh | curtain | sildur | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_transfer_off_dh-on | t6dh | transfer | off | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_transfer_complementary_dh-on | t6dh | transfer | complementary | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_transfer_bsl_dh-on | t6dh | transfer | bsl | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_transfer_sildur_dh-on | t6dh | transfer | sildur | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_village_off_dh-on | t6dh | village | off | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_village_complementary_dh-on | t6dh | village | complementary | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_village_bsl_dh-on | t6dh | village | bsl | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6dh_village_sildur_dh-on | t6dh | village | sildur | on | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_ship_off_dh-off | t6 | chapter02_ship | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_ship_complementary_dh-off | t6 | chapter02_ship | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_ship_bsl_dh-off | t6 | chapter02_ship | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_ship_sildur_dh-off | t6 | chapter02_ship | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_fog_max_off_dh-off | t6 | chapter02_fog_max | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_fog_max_complementary_dh-off | t6 | chapter02_fog_max | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_fog_max_bsl_dh-off | t6 | chapter02_fog_max | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_fog_max_sildur_dh-off | t6 | chapter02_fog_max | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_cargo_mountain_off_dh-off | t6 | chapter02_cargo_mountain | off | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_cargo_mountain_complementary_dh-off | t6 | chapter02_cargo_mountain | complementary | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_cargo_mountain_bsl_dh-off | t6 | chapter02_cargo_mountain | bsl | off | unmeasured |  |  |  |  | out_of_scope |  |
| t6_ch02_cargo_mountain_sildur_dh-off | t6 | chapter02_cargo_mountain | sildur | off | unmeasured |  |  |  |  | out_of_scope |  |

## 解釈

- ここは証跡台帳であり、client FPSの合格線を勝手に確定しない。閾値の新設・変更はユーザー承認が必要。
- `unmeasured` は失敗ではなく未実施。公開前ゲートでは必須行の未測定を残さない。
- VRAMは環境依存値。GPU memory helperが使えない環境では空欄またはblocked理由を残し、推測で埋めない。
