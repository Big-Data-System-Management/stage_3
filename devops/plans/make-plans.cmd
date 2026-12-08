@echo off
setlocal enabledelayedexpansion
set here=%~dp0
set count=0
for %%a in (%*) do set /a count+=1
if %count% lss 3 (
    echo Usage: devops\plans\make-plans.cmd GATEWAY_IP WORKER_IP WORKER_IP [MORE_IPS]
    echo With 3 or 4 addresses: PC1 is the gateway, PC2 and PC3 are workers, PC4 runs the load.
    echo With 5 or more: PC1 is the gateway, PC2 to PC5 are workers, the rest run the load.
    exit /b 64
)
set last=3
set mongo=PC2
set steps=benchmark-three-pcs
if %count% geq 5 (
    set last=5
    set mongo=PC2,PC3,PC4
    set steps=benchmark
)
set index=0
set workers=
set clients=
for %%a in (%*) do (
    set /a index+=1
    if !index! equ 1 (
        set gateway=PC1@%%a
    ) else if !index! leq !last! (
        set workers=!workers!,PC!index!@%%a
    ) else (
        set clients=!clients!,PC!index!@%%a
    )
)
> central.properties (
    echo design=central
    echo mongo=!mongo!
    echo search.check.path=/ready
    echo agent.token=stage3
    echo gateway=!gateway!
    echo workers=!workers:~1!
    if defined clients echo clients=!clients:~1!
)
> replicated.properties (
    echo design=replicated
    echo search.check.path=/ready
    echo agent.token=stage3
    echo gateway=!gateway!
    echo workers=!workers:~1!
    if defined clients echo clients=!clients:~1!
)
copy /y "%here%%steps%.example.txt" central.steps > nul
copy /y "%here%%steps%-replicated.example.txt" replicated.steps > nul
echo Wrote central.properties, replicated.properties, central.steps and replicated.steps.
echo Plan of the central design:
type central.properties
