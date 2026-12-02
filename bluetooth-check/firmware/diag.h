#ifndef BT_DIAG_H
#define BT_DIAG_H
typedef struct { unsigned char used, hi, lo; } DiagRx;
void diag_beacon(unsigned char out[4]);
int diag_byte(DiagRx *rx, unsigned char byte, unsigned char out[4]);
#endif
