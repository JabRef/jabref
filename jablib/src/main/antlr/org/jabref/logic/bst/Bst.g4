grammar Bst;

@header {
package org.jabref.logic.bst;
}

// Lexer

STRINGS : 'STRINGS';
INTEGERS : 'INTEGERS';
FUNCTION : 'FUNCTION';
EXECUTE : 'EXECUTE';
SORT : 'SORT';
ITERATE : 'ITERATE';
REVERSE : 'REVERSE';
ENTRY : 'ENTRY';
READ : 'READ';
MACRO : 'MACRO';

GT : '>';
LT : '<';
EQUAL : '=';
ASSIGN : ':=';
ADD : '+';
SUB : '-';
CONCAT : '*';
LBRACE : '{';
RBRACE : '}';

fragment LETTER : ('a'..'z'|'A'..'Z'|'.'|'$');
fragment NUMERAL : ('0'..'9');

// Hyphens are legal anywhere after the first letter, including consecutive and trailing hyphens.
// See Designing BibTeX Styles, section 5.1: https://mirrors.ctan.org/biblio/bibtex/base/btxhak.pdf
IDENTIFIER : LETTER (LETTER|NUMERAL|'_'|'-')*;
INTEGER : '#' ('+'|'-')? NUMERAL+;
QUOTED : '\'' IDENTIFIER;
STRING : '"' (~('"'))* '"';

WS: [ \r\n\t]+ -> skip;
LINE_COMMENT : '%' ~('\n'|'\r')* '\r'? '\n' -> skip;

// Parser

bstFile
    : commands+ EOF
    ;

commands
    : STRINGS ids=idListObl                                           #stringsCommand
    | INTEGERS ids=idListObl                                          #integersCommand
    | FUNCTION LBRACE id=identifier RBRACE function=stack             #functionCommand
    | MACRO LBRACE id=identifier RBRACE LBRACE repl=STRING RBRACE     #macroCommand
    | READ                                                            #readCommand
    | EXECUTE LBRACE bstFunction RBRACE                               #executeCommand
    | ITERATE LBRACE bstFunction RBRACE                               #iterateCommand
    | REVERSE LBRACE bstFunction RBRACE                               #reverseCommand
    | ENTRY idListOpt idListOpt idListOpt                             #entryCommand
    | SORT                                                            #sortCommand
    ;

identifier
    : IDENTIFIER
    ;

// Obligatory identifier list
idListObl
    : LBRACE identifier+ RBRACE
    ;

// Optional identifier list
idListOpt
    : LBRACE identifier* RBRACE
    ;

bstFunction
    : LT | GT | EQUAL | ADD | SUB | ASSIGN | CONCAT
    | identifier
    ;

stack
    : LBRACE stackitem* RBRACE
    ;

stackitem
    : bstFunction
    | STRING
    | INTEGER
    | QUOTED
    | stack
    ;
