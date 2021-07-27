package com.bocit.bdap.util;

import java.text.SimpleDateFormat;
import java.util.Date;

public class DateConventionUtil {

    public static String dateToString(Date date, String pattern){
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat(pattern);
        return simpleDateFormat.format(date);
    }
}
