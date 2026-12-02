#include <stdio.h>
#include <fcntl.h>
#include <io.h>
#include "diag.h"
int main(void) {
    unsigned char frame[4]; DiagRx rx = {0}; int c;
    _setmode(_fileno(stdin), _O_BINARY); _setmode(_fileno(stdout), _O_BINARY);
    diag_beacon(frame); fwrite(frame,1,4,stdout); fflush(stdout);
    while ((c=getchar())!=EOF) if (diag_byte(&rx,(unsigned char)c,frame)) {
        fwrite(frame,1,4,stdout); fflush(stdout);
    }
    return 0;
}
