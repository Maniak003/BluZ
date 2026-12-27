
#include "oled_display.h"
#include "ssd1306_fonts.h"

/* Обновление дисплея */
void redraw_display(void) {
	char display_string[40] = {0};

	HAL_I2C_DeInit(&hi2c1);
	MX_I2C1_Init();
	ssd1306_Init();
	//ssd1306_Fill(White);
	Voltage.Float = currVoltage * battKoeff.Float;

	sprintf((char *) display_string, "tm:%lu bat:%0.2f", currentTime, Voltage.Float);
	ssd1306_SetCursor(1, 1);
	ssd1306_WriteString(display_string, Font_6x8, White);

	sprintf((char *) display_string, "cn:%lu cps:%0lu", pulseCounter, CPS);
	ssd1306_SetCursor(1, 9);
	ssd1306_WriteString(display_string, Font_6x8, White);

	if (connectFlag) {
		sprintf((char *) display_string, "BT: Conn");
	} else {
		sprintf((char *) display_string, "BT: Discon");
	}
	ssd1306_SetCursor(1, 17);
	ssd1306_WriteString(display_string, Font_6x8, White);

	ssd1306_UpdateScreen();
}
