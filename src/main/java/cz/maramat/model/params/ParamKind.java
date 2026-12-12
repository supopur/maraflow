package cz.maramat.model.params;

/** What a block parameter holds. Each kind has exactly one editor, used by every dialog and table. */
public enum ParamKind {
    TEXT,
    INT,
    FLOAT,
    BOOL,
    /** Fixed list of options. */
    ENUM,
    /** List of suggested options, any value allowed. */
    ENUM_EDITABLE,
    DATA_TYPE,

    // Hardware resources. Values are the names the compiler expects.
    DIGITAL_INPUT,
    DIGITAL_OUTPUT,
    /** Digital output or None. */
    DIGITAL_OUTPUT_OPTIONAL,
    /** Bidirectional DIO, used for buses such as I2C or 1-Wire. */
    DIO,
    /** Digital or analog input, IREF. */
    INPUT_CHANNEL,
    /** Digital or analog output, OREF. */
    OUTPUT_CHANNEL,
    /** PWM channel, hardware or software list depending on the PwmMode sibling parameter. */
    PWM_CHANNEL,
    /** Raw MCU pin such as PB12. */
    MCU_PIN,

    I2C_ADDRESS,
    HEX_BYTE,
    IP_ADDRESS,
    URL,
    /** Register or tag name known to the project. */
    TAG,
    TIME_OF_DAY,
    /** Seven characters, Monday first, '1' for an active day. */
    WEEK_DAYS,
    /** Four characters, '1' for an active display digit. */
    DIGIT_MASK,
    /** Edited by a dedicated dialog, shown read-only in tables. */
    LOOKUP_TABLE,
    ONE_WIRE_ROM,
    /** Kept in the block, never shown. */
    HIDDEN;

    public boolean isPin() {
        return switch (this) {
            case DIGITAL_INPUT, DIGITAL_OUTPUT, DIGITAL_OUTPUT_OPTIONAL, DIO, INPUT_CHANNEL, OUTPUT_CHANNEL,
                 PWM_CHANNEL, MCU_PIN -> true;
            default -> false;
        };
    }

    /** True when the block drives the pin, so two users of it are a conflict. */
    public boolean drivesPin() {
        return switch (this) {
            case DIGITAL_OUTPUT, DIGITAL_OUTPUT_OPTIONAL, DIO, OUTPUT_CHANNEL, PWM_CHANNEL, MCU_PIN -> true;
            default -> false;
        };
    }

    /** True when the value must come from the option list. */
    public boolean isClosedList() {
        return switch (this) {
            case ENUM, DATA_TYPE, BOOL, DIGITAL_INPUT, DIGITAL_OUTPUT, DIGITAL_OUTPUT_OPTIONAL, DIO,
                 INPUT_CHANNEL, OUTPUT_CHANNEL, PWM_CHANNEL, MCU_PIN -> true;
            default -> false;
        };
    }
}
