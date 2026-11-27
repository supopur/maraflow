package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Single source of truth for the F407PLC ("Duino - S", STM32F407VET6) hardware pin map.
 * MCU pins are directly exposed at 3.3V logic / 0..3.3V analog.
 */
public final class TargetPinMap {

    public static final int[] VALID_DIO_NUMBERS = {
            2, 3, 4, 5, 6, 7,
            9, 10, 11, 12, 13, 14, 15,
            16, 17, 18, 19, 20, 21,
            22, 23, 24, 25, 26, 27
    };

    /** Conventional DO pin numbers backed by hardware PWM timers (TIM4, TIM3/TIM8, TIM1). */
    public static final int[] HW_PWM_DIO_NUMBERS = {
            4, 5, 6, 7,
            9, 10, 11, 12,
            23, 24
    };

    public static final int AI_COUNT = 4;
    public static final int AO_COUNT = 2;

    public record PwmChannelSpec(int dioNum, boolean softPwm, boolean valid) {}

    private TargetPinMap() {}

    public static String[] diChannels() {
        String[] out = new String[VALID_DIO_NUMBERS.length];
        for (int i = 0; i < VALID_DIO_NUMBERS.length; i++) {
            out[i] = "DI" + VALID_DIO_NUMBERS[i];
        }
        return out;
    }

    public static String[] doChannels() {
        String[] out = new String[VALID_DIO_NUMBERS.length];
        for (int i = 0; i < VALID_DIO_NUMBERS.length; i++) {
            out[i] = "DO" + VALID_DIO_NUMBERS[i];
        }
        return out;
    }

    public static String[] doChannelsWithNone() {
        String[] out = new String[VALID_DIO_NUMBERS.length + 1];
        out[0] = "None";
        for (int i = 0; i < VALID_DIO_NUMBERS.length; i++) {
            out[i + 1] = "DO" + VALID_DIO_NUMBERS[i];
        }
        return out;
    }

    public static String[] dioPinIds() {
        String[] out = new String[VALID_DIO_NUMBERS.length];
        for (int i = 0; i < VALID_DIO_NUMBERS.length; i++) {
            out[i] = "DIO" + VALID_DIO_NUMBERS[i];
        }
        return out;
    }

    public static String[] irefChannels() {
        List<String> list = new ArrayList<>(VALID_DIO_NUMBERS.length + AI_COUNT);
        for (int n : VALID_DIO_NUMBERS) list.add("DI" + n);
        for (int i = 0; i < AI_COUNT; i++) list.add("AI" + i);
        return list.toArray(String[]::new);
    }

    public static String[] orefChannels() {
        List<String> list = new ArrayList<>(VALID_DIO_NUMBERS.length + AO_COUNT);
        for (int n : VALID_DIO_NUMBERS) list.add("DO" + n);
        for (int i = 0; i < AO_COUNT; i++) list.add("AO" + i);
        return list.toArray(String[]::new);
    }

    /** Hardware-timer PWM channel names: PWM{DO#} (e.g. PWM4..PWM7, PWM9..PWM12, PWM23..PWM24). */
    public static String[] hwPwmChannels() {
        String[] out = new String[HW_PWM_DIO_NUMBERS.length];
        for (int i = 0; i < HW_PWM_DIO_NUMBERS.length; i++) {
            out[i] = "PWM" + HW_PWM_DIO_NUMBERS[i];
        }
        return out;
    }

    /** Software PWM channel names: SOFTPWM{DO#} on any valid DO pin. */
    public static String[] softPwmChannels() {
        String[] out = new String[VALID_DIO_NUMBERS.length];
        for (int i = 0; i < VALID_DIO_NUMBERS.length; i++) {
            out[i] = "SOFTPWM" + VALID_DIO_NUMBERS[i];
        }
        return out;
    }

    public static boolean isValidDio(int dioNum) {
        for (int n : VALID_DIO_NUMBERS) {
            if (n == dioNum) return true;
        }
        return false;
    }

    public static boolean isHwPwmCapable(int dioNum) {
        for (int n : HW_PWM_DIO_NUMBERS) {
            if (n == dioNum) return true;
        }
        return false;
    }

    public static boolean isLowCurrent3mA(int dioNum) {
        return dioNum >= 25 && dioNum <= 27;
    }

    public static String timerBankForDio(int dioNum) {
        return switch (dioNum) {
            case 4, 5, 6, 7 -> "TIM4";
            case 9, 10, 11, 12 -> "TIM3/TIM8";
            case 23, 24 -> "TIM1";
            default -> "";
        };
    }

    public static String mcuPinForDio(int dioNum) {
        return switch (dioNum) {
            case 2 -> "PD10"; case 3 -> "PD11";
            case 4 -> "PD12"; case 5 -> "PD13"; case 6 -> "PD14"; case 7 -> "PD15";
            case 9 -> "PC6";  case 10 -> "PC7"; case 11 -> "PC8"; case 12 -> "PC9";
            case 13 -> "PC10"; case 14 -> "PB2"; case 15 -> "PE7"; case 16 -> "PC11";
            case 17 -> "PC12"; case 18 -> "PD0"; case 19 -> "PD1"; case 20 -> "PD2";
            case 21 -> "PD3";  case 22 -> "PE15"; case 23 -> "PE14"; case 24 -> "PE13";
            case 25 -> "PC13"; case 26 -> "PC14"; case 27 -> "PC15";
            default -> "";
        };
    }

    /**
     * Migrates pre-v2 legacy PWM0..PWM7 channel names to PWM{DO#} (PWM4..7, PWM9..12).
     */
    public static String migrateLegacyPwmChannel(String channel) {
        if (channel == null) return "PWM4";
        String u = channel.trim().toUpperCase();
        return switch (u) {
            case "PWM0" -> "PWM4";
            case "PWM1" -> "PWM5";
            case "PWM2" -> "PWM6";
            case "PWM3" -> "PWM7";
            case "PWM4" -> "PWM9";
            case "PWM5" -> "PWM10";
            case "PWM6" -> "PWM11";
            case "PWM7" -> "PWM12";
            default -> channel.trim();
        };
    }

    /**
     * Parses PWM{DO#}, SOFTPWM{DO#}, DO{N}, or DIO{N} into (dioNum, softPwm, valid).
     */
    public static PwmChannelSpec parsePwmChannel(String raw, boolean forceSoftMode) {
        if (raw == null || raw.isBlank()) {
            return new PwmChannelSpec(4, forceSoftMode, false);
        }
        String u = raw.trim().toUpperCase();
        boolean soft = forceSoftMode || u.startsWith("SOFTPWM");
        String digits = u.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            return new PwmChannelSpec(4, soft, false);
        }
        int num;
        try {
            num = Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            return new PwmChannelSpec(4, soft, false);
        }
        /* Handle legacy PWM0..PWM3 if encountered directly */
        if (!soft && u.startsWith("PWM") && num >= 0 && num <= 3) {
            num = num + 4;
        }
        boolean valid = soft ? isValidDio(num) : isHwPwmCapable(num);
        return new PwmChannelSpec(num, soft, valid);
    }
}
