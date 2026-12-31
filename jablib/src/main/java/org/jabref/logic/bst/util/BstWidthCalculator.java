package org.jabref.logic.bst.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

///
/// The |built_in| function {\.{purify\$}} pops the top (string) literal, removes
/// nonalphanumeric characters except for |white_space| and |sep_char| characters
/// (these get converted to a |space|) and removes certain alphabetic characters
/// contained in the control sequences associated with a special character, and
/// pushes the resulting string. If the literal isn't a string, it complains and
/// pushes the null string.
public class BstWidthCalculator {

    private static final Logger LOGGER = LoggerFactory.getLogger(BstWidthCalculator.class);

    /*
     * Quoted from Bibtex:
     *
     * Now we initialize the system-dependent |char_width| array, for which
     * |space| is the only |white_space| character given a nonzero printing
     * width. The widths here are taken from Stanford's June~'87 $cmr10$~font
     * and represent hundredths of a point (rounded), but since they're used
     * only for relative comparisons, the units have no meaning.
     */

    private static final int[] WIDTHS = new int[128];

    static {
        WIDTHS[32] = 278;
        WIDTHS[33] = 278;
        WIDTHS[34] = 500;
        WIDTHS[35] = 833;
        WIDTHS[36] = 500;
        WIDTHS[37] = 833;
        WIDTHS[38] = 778;
        WIDTHS[39] = 278;
        WIDTHS[40] = 389;
        WIDTHS[41] = 389;
        WIDTHS[42] = 500;
        WIDTHS[43] = 778;
        WIDTHS[44] = 278;
        WIDTHS[45] = 333;
        WIDTHS[46] = 278;
        WIDTHS[47] = 500;
        WIDTHS[48] = 500;
        WIDTHS[49] = 500;
        WIDTHS[50] = 500;
        WIDTHS[51] = 500;
        WIDTHS[52] = 500;
        WIDTHS[53] = 500;
        WIDTHS[54] = 500;
        WIDTHS[55] = 500;
        WIDTHS[56] = 500;
        WIDTHS[57] = 500;
        WIDTHS[58] = 278;
        WIDTHS[59] = 278;
        WIDTHS[60] = 278;
        WIDTHS[61] = 778;
        WIDTHS[62] = 472;
        WIDTHS[63] = 472;
        WIDTHS[64] = 778;
        WIDTHS[65] = 750;
        WIDTHS[66] = 708;
        WIDTHS[67] = 722;
        WIDTHS[68] = 764;
        WIDTHS[69] = 681;
        WIDTHS[70] = 653;
        WIDTHS[71] = 785;
        WIDTHS[72] = 750;
        WIDTHS[73] = 361;
        WIDTHS[74] = 514;
        WIDTHS[75] = 778;
        WIDTHS[76] = 625;
        WIDTHS[77] = 917;
        WIDTHS[78] = 750;
        WIDTHS[79] = 778;
        WIDTHS[80] = 681;
        WIDTHS[81] = 778;
        WIDTHS[82] = 736;
        WIDTHS[83] = 556;
        WIDTHS[84] = 722;
        WIDTHS[85] = 750;
        WIDTHS[86] = 750;
        WIDTHS[87] = 1028;
        WIDTHS[88] = 750;
        WIDTHS[89] = 750;
        WIDTHS[90] = 611;
        WIDTHS[91] = 278;
        WIDTHS[92] = 500;
        WIDTHS[93] = 278;
        WIDTHS[94] = 500;
        WIDTHS[95] = 278;
        WIDTHS[96] = 278;
        WIDTHS[97] = 500;
        WIDTHS[98] = 556;
        WIDTHS[99] = 444;
        WIDTHS[100] = 556;
        WIDTHS[101] = 444;
        WIDTHS[102] = 306;
        WIDTHS[103] = 500;
        WIDTHS[104] = 556;
        WIDTHS[105] = 278;
        WIDTHS[106] = 306;
        WIDTHS[107] = 528;
        WIDTHS[108] = 278;
        WIDTHS[109] = 833;
        WIDTHS[110] = 556;
        WIDTHS[111] = 500;
        WIDTHS[112] = 556;
        WIDTHS[113] = 528;
        WIDTHS[114] = 392;
        WIDTHS[115] = 394;
        WIDTHS[116] = 389;
        WIDTHS[117] = 556;
        WIDTHS[118] = 528;
        WIDTHS[119] = 722;
        WIDTHS[120] = 528;
        WIDTHS[121] = 528;
        WIDTHS[122] = 444;
        WIDTHS[123] = 500;
        WIDTHS[124] = 1000;
        WIDTHS[125] = 500;
        WIDTHS[126] = 500;
    }

    private BstWidthCalculator() {
    }

    private static int getSpecialCharWidth(char[] c, int pos) {
        if ((pos + 1) < c.length) {
            if ((c[pos] == 'o') && (c[pos + 1] == 'e')) {
                return 778;
            }
            if ((c[pos] == 'O') && (c[pos + 1] == 'E')) {
                return 1014;
            }
            if ((c[pos] == 'a') && (c[pos + 1] == 'e')) {
                return 722;
            }
            if ((c[pos] == 'A') && (c[pos + 1] == 'E')) {
                return 903;
            }
            if ((c[pos] == 's') && (c[pos + 1] == 's')) {
                return 500;
            }
        }
        return BstWidthCalculator.getCharWidth(c[pos]);
    }

    public static int getCharWidth(char c) {
        if (c < WIDTHS.length) {
            return WIDTHS[c];
        } else {
            return 0;
        }
    }

    public static int width(String toMeasure) {
        /*
         * From Bibtex: We use the natural width for all but special characters,
         * and we complain if the string isn't brace-balanced.
         */

        int i = 0;
        int n = toMeasure.length();
        int braceLevel = 0;
        char[] c = toMeasure.toCharArray();
        int result = 0;

        /*
         * From Bibtex:
         *
         * We use the natural widths of all characters except that some
         * characters have no width: braces, control sequences (except for the
         * usual 13 accented and foreign characters, whose widths are given in
         * the next module), and |white_space| following control sequences (even
         * a null control sequence).
         *
         */
        while (i < n) {
            if (c[i] == '{') {
                braceLevel++;
                if ((braceLevel == 1) && ((i + 1) < n) && (c[i + 1] == '\\')) {
                    i++; // skip brace
                    while ((i < n) && (braceLevel > 0)) {
                        i++; // skip backslash

                        int afterBackslash = i;
                        while ((i < n) && Character.isLetter(c[i])) {
                            i++;
                        }
                        if ((i < n) && (i == afterBackslash)) {
                            i++; // Skip non-alpha control seq
                        } else {
                            if (BstCaseChanger.findSpecialChar(c, afterBackslash).isPresent()) {
                                result += BstWidthCalculator.getSpecialCharWidth(c, afterBackslash);
                            }
                        }
                        while ((i < n) && Character.isWhitespace(c[i])) {
                            i++;
                        }
                        while ((i < n) && (braceLevel > 0) && (c[i] != '\\')) {
                            if (c[i] == '}') {
                                braceLevel--;
                            } else if (c[i] == '{') {
                                braceLevel++;
                            } else {
                                result += BstWidthCalculator.getCharWidth(c[i]);
                            }
                            i++;
                        }
                    }
                    continue;
                }
            } else if (c[i] == '}') {
                if (braceLevel > 0) {
                    braceLevel--;
                } else {
                    LOGGER.warn("Too many closing braces in string: {}", toMeasure);
                }
            }
            result += BstWidthCalculator.getCharWidth(c[i]);
            i++;
        }
        if (braceLevel > 0) {
            LOGGER.warn("No enough closing braces in string: {}", toMeasure);
        }
        return result;
    }
}
