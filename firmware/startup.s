                PRESERVE8
                THUMB
                AREA    STACK, NOINIT, READWRITE, ALIGN=3
Stack_Mem       SPACE   0x400
__initial_sp
                EXPORT  __initial_sp
                AREA    RESET, DATA, READONLY
                EXPORT  __Vectors
                IMPORT  SysTick_Handler
__Vectors       DCD     __initial_sp, Reset_Handler
                GBLA    idx
idx             SETA    0
                WHILE   idx < 13
                DCD     Default_Handler
idx             SETA    idx+1
                WEND
                DCD     SysTick_Handler
idx             SETA    0
                WHILE   idx < 60
                DCD     Default_Handler
idx             SETA    idx+1
                WEND
                AREA    |.text|, CODE, READONLY
Reset_Handler   PROC
                EXPORT  Reset_Handler
                IMPORT  __main
                LDR     R0, =__main
                BX      R0
                ENDP
Default_Handler PROC
                B       .
                ENDP
                ALIGN
                END
