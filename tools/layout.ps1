# Display structural information only. Never emit chat contents or user-created titles.
$ErrorActionPreference='Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$process=Get-Process -Name ChatGPT | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1
if (!$process) {throw 'The ChatGPT window is not accessible here.'}
$win=[System.Windows.Automation.AutomationElement]::FromHandle($process.MainWindowHandle)
$cond=New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ControlTypeProperty,[System.Windows.Automation.ControlType]::Document)
$doc=$win.FindFirst([System.Windows.Automation.TreeScope]::Descendants,$cond)
$walker=[System.Windows.Automation.TreeWalker]::ControlViewWalker
function Show-ChatLayout($elem,$depth) {
  $s=$elem.Current
  $r=$s.BoundingRectangle
  $tag=$s.ControlType.ProgrammaticName.Substring(12)
  $name=$s.Name
  if ($name -notmatch '^(新建|新建聊天|新对话|开启新对话|发起新对话|新聊天|新建对话|发送|发送消息|停止|新建任务|Codex|ChatGPT|停止生成|复制|复制文本|输入消息|Reply|New chat|Send|Copy|Stop|Ask anything|询问任何问题|新建线程|项目|添加文件|工作|聊天|对话|打开侧边栏|关闭侧边栏|切换侧边栏|切换边栏|聊天记录|最近|新建会话|新会话|最近使用|新的聊天|停止响应|排队|立即发送|停止回复|切换到聊天|切换到 Codex|线程|搜索|搜索聊天|回复|会话|返回|前进|侧边栏|发送提示|停止任务)$') {$name=if($name){'len'+$name.Length}else{''}}
  $cls=($s.ClassName -split ' ')[0]
  if($cls.Length -gt 31) {$cls=$cls.Substring(0,31)}
  if($r.IsEmpty){$pos='-'}else{$pos="$([int]$r.Left) $([int]$r.Top) $([int]$r.Width)x$([int]$r.Height)"}
  if(($r.X -gt 310 -or $r.Y -lt 480 -or $r.X -eq 0) -and $tag -notin 'Image','Separator','StatusBar') {
    ('  '*$depth)+$tag+' '+$pos+' '+$name+' '+$cls
  }
  $e=$walker.GetFirstChild($elem)
  while ($e -and $depth -lt 30) {Show-ChatLayout $e ($depth+1); $e=$walker.GetNextSibling($e)}
}
Show-ChatLayout $doc 0
