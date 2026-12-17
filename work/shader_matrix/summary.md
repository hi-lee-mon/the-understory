# client性能計測summary（生成ビュー）

<!-- GENERATED FILE: edit work/shader_matrix/matrix.csv and run python3 scripts/client_perf_matrix.py generate-summary -->

frame CSVは先頭2秒を過渡として除外して集計する。VRAMはGPU memory CSVの `Local Usage` max。空欄は未測定。

| run_id | gate | scene | shader | DH | status | fps mean/min | frame ms mean/p95/max | entities max | VRAM MiB max | measured_on |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| t6_boss_off_dh-off | t6 | boss | off | off | unmeasured |  |  |  |  |  |
| t6_boss_complementary_dh-off | t6 | boss | complementary | off | unmeasured |  |  |  |  |  |
| t6_boss_bsl_dh-off | t6 | boss | bsl | off | unmeasured |  |  |  |  |  |
| t6_boss_sildur_dh-off | t6 | boss | sildur | off | unmeasured |  |  |  |  |  |
| t6_curtain_off_dh-off | t6 | curtain | off | off | unmeasured |  |  |  |  |  |
| t6_curtain_complementary_dh-off | t6 | curtain | complementary | off | unmeasured |  |  |  |  |  |
| t6_curtain_bsl_dh-off | t6 | curtain | bsl | off | unmeasured |  |  |  |  |  |
| t6_curtain_sildur_dh-off | t6 | curtain | sildur | off | unmeasured |  |  |  |  |  |
| t6_transfer_off_dh-off | t6 | transfer | off | off | unmeasured |  |  |  |  |  |
| t6_transfer_complementary_dh-off | t6 | transfer | complementary | off | unmeasured |  |  |  |  |  |
| t6_transfer_bsl_dh-off | t6 | transfer | bsl | off | unmeasured |  |  |  |  |  |
| t6_transfer_sildur_dh-off | t6 | transfer | sildur | off | unmeasured |  |  |  |  |  |
| t6_village_off_dh-off | t6 | village | off | off | unmeasured |  |  |  |  |  |
| t6_village_complementary_dh-off | t6 | village | complementary | off | unmeasured |  |  |  |  |  |
| t6_village_bsl_dh-off | t6 | village | bsl | off | unmeasured |  |  |  |  |  |
| t6_village_sildur_dh-off | t6 | village | sildur | off | unmeasured |  |  |  |  |  |
| a7_vista_off_dh-off | a7 | vista | off | off | unmeasured |  |  |  |  |  |
| a7_vista_off_dh-on | a7 | vista | off | on | unmeasured |  |  |  |  |  |
| a7_vista_complementary_dh-off | a7 | vista | complementary | off | unmeasured |  |  |  |  |  |
| a7_vista_complementary_dh-on | a7 | vista | complementary | on | unmeasured |  |  |  |  |  |
| a7_vista_bsl_dh-off | a7 | vista | bsl | off | unmeasured |  |  |  |  |  |
| a7_vista_bsl_dh-on | a7 | vista | bsl | on | unmeasured |  |  |  |  |  |
| a7_vista_sildur_dh-off | a7 | vista | sildur | off | unmeasured |  |  |  |  |  |
| a7_vista_sildur_dh-on | a7 | vista | sildur | on | unmeasured |  |  |  |  |  |
| t6dh_boss_off_dh-on | t6dh | boss | off | on | unmeasured |  |  |  |  |  |
| t6dh_boss_complementary_dh-on | t6dh | boss | complementary | on | unmeasured |  |  |  |  |  |
| t6dh_boss_bsl_dh-on | t6dh | boss | bsl | on | unmeasured |  |  |  |  |  |
| t6dh_boss_sildur_dh-on | t6dh | boss | sildur | on | unmeasured |  |  |  |  |  |
| t6dh_curtain_off_dh-on | t6dh | curtain | off | on | unmeasured |  |  |  |  |  |
| t6dh_curtain_complementary_dh-on | t6dh | curtain | complementary | on | unmeasured |  |  |  |  |  |
| t6dh_curtain_bsl_dh-on | t6dh | curtain | bsl | on | unmeasured |  |  |  |  |  |
| t6dh_curtain_sildur_dh-on | t6dh | curtain | sildur | on | unmeasured |  |  |  |  |  |
| t6dh_transfer_off_dh-on | t6dh | transfer | off | on | unmeasured |  |  |  |  |  |
| t6dh_transfer_complementary_dh-on | t6dh | transfer | complementary | on | unmeasured |  |  |  |  |  |
| t6dh_transfer_bsl_dh-on | t6dh | transfer | bsl | on | unmeasured |  |  |  |  |  |
| t6dh_transfer_sildur_dh-on | t6dh | transfer | sildur | on | unmeasured |  |  |  |  |  |
| t6dh_village_off_dh-on | t6dh | village | off | on | unmeasured |  |  |  |  |  |
| t6dh_village_complementary_dh-on | t6dh | village | complementary | on | unmeasured |  |  |  |  |  |
| t6dh_village_bsl_dh-on | t6dh | village | bsl | on | unmeasured |  |  |  |  |  |
| t6dh_village_sildur_dh-on | t6dh | village | sildur | on | unmeasured |  |  |  |  |  |

## 解釈

- ここは証跡台帳であり、client FPSの合格線を勝手に確定しない。閾値の新設・変更はユーザー承認が必要。
- `unmeasured` は失敗ではなく未実施。公開前ゲートでは必須行の未測定を残さない。
- VRAMは環境依存値。GPU memory helperが使えない環境では空欄またはblocked理由を残し、推測で埋めない。
